package com.example.shizuku

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import androidx.annotation.Keep
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Privileged Shizuku UserService executing inside Shizuku's ADB shell (uid=2000) or root (uid=0)
 * process. Communicates over standard Android Binder Parcel transactions with zero AIDL build
 * overhead so ADB-level commands work cleanly across Android 7 through Android 16+.
 */
@Keep
class ShizukuAdbUserService : Binder() {

    companion object {
        const val INTERFACE_DESCRIPTOR = "com.example.shizuku.IShizukuAdbService"
        const val TRANSACTION_PING = IBinder.FIRST_CALL_TRANSACTION + 1
        const val TRANSACTION_EXEC_ARGV = IBinder.FIRST_CALL_TRANSACTION + 2
        const val TRANSACTION_EXEC_SHELL = IBinder.FIRST_CALL_TRANSACTION + 3
        const val TRANSACTION_DESTROY = IBinder.FIRST_CALL_TRANSACTION + 4
        private const val MAX_OUTPUT_BYTES = 128 * 1024
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        return when (code) {
            INTERFACE_TRANSACTION -> {
                reply?.writeString(INTERFACE_DESCRIPTOR)
                true
            }
            TRANSACTION_PING -> {
                data.enforceInterface(INTERFACE_DESCRIPTOR)
                val uid = Process.myUid()
                val pid = Process.myPid()
                val label = when (uid) {
                    0 -> "Root (uid=0)"
                    2000 -> "ADB Shell (uid=2000)"
                    else -> "Privileged (uid=$uid)"
                }
                reply?.writeNoException()
                reply?.writeInt(uid)
                reply?.writeInt(pid)
                reply?.writeString(label)
                true
            }
            TRANSACTION_EXEC_ARGV -> {
                data.enforceInterface(INTERFACE_DESCRIPTOR)
                val argv = data.createStringArray() ?: emptyArray()
                val timeoutMs = data.readLong().coerceIn(1_000L, 30_000L)
                val result = runProcess(argv.toList(), timeoutMs)
                reply?.writeNoException()
                reply?.writeInt(result.exitCode)
                reply?.writeString(result.stdout)
                reply?.writeString(result.stderr)
                reply?.writeInt(if (result.timedOut) 1 else 0)
                true
            }
            TRANSACTION_EXEC_SHELL -> {
                data.enforceInterface(INTERFACE_DESCRIPTOR)
                val command = data.readString().orEmpty()
                val timeoutMs = data.readLong().coerceIn(1_000L, 30_000L)
                val result = runProcess(listOf("/system/bin/sh", "-c", command), timeoutMs)
                reply?.writeNoException()
                reply?.writeInt(result.exitCode)
                reply?.writeString(result.stdout)
                reply?.writeString(result.stderr)
                reply?.writeInt(if (result.timedOut) 1 else 0)
                true
            }
            TRANSACTION_DESTROY -> {
                data.enforceInterface(INTERFACE_DESCRIPTOR)
                reply?.writeNoException()
                Thread {
                    runCatching { Thread.sleep(80L) }
                    System.exit(0)
                }.start()
                true
            }
            else -> super.onTransact(code, data, reply, flags)
        }
    }

    private data class ProcessOutcome(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
        val timedOut: Boolean
    )

    private fun runProcess(argv: List<String>, timeoutMs: Long): ProcessOutcome {
        if (argv.isEmpty() || argv.first().isBlank()) {
            return ProcessOutcome(-1, "", "Empty command argv", false)
        }
        return try {
            val proc = ProcessBuilder(argv).start()
            val stdoutHolder = arrayOf("")
            val stderrHolder = arrayOf("")

            val outThread = Thread { stdoutHolder[0] = readStreamCapped(proc.inputStream) }.apply { start() }
            val errThread = Thread { stderrHolder[0] = readStreamCapped(proc.errorStream) }.apply { start() }

            val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
            }
            outThread.join(1_000L)
            errThread.join(1_000L)

            val code = if (finished) proc.exitValue() else -124
            ProcessOutcome(
                exitCode = code,
                stdout = stdoutHolder[0],
                stderr = stderrHolder[0],
                timedOut = !finished
            )
        } catch (e: Exception) {
            ProcessOutcome(
                exitCode = -1,
                stdout = "",
                stderr = e.localizedMessage ?: e.javaClass.simpleName,
                timedOut = false
            )
        }
    }

    private fun readStreamCapped(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        var truncated = false
        try {
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                val remaining = MAX_OUTPUT_BYTES - total
                if (remaining > 0) {
                    val toWrite = n.coerceAtMost(remaining)
                    out.write(buf, 0, toWrite)
                    total += toWrite
                    if (toWrite < n) truncated = true
                } else {
                    truncated = true
                }
            }
        } catch (_: Exception) {
            // Stream closed on destroy
        }
        val text = out.toString("UTF-8")
        return if (truncated) "$text\n... [output truncated at ${MAX_OUTPUT_BYTES / 1024}KB]" else text
    }
}
