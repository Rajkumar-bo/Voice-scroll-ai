package com.example.mcp

import android.net.TrafficStats
import android.os.Process
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Snapshot of real tunnel / process network telemetry at a point in time.
 */
data class TunnelTelemetryPoint(
    val timestampMs: Long,
    val latencyMs: Long?,
    val wsRttMs: Long?,
    val rxKbps: Float,
    val txKbps: Float,
    val totalRxBytes: Long,
    val totalTxBytes: Long,
    val reachable: Boolean
) {
    val effectiveLatencyMs: Long?
        get() = latencyMs ?: wsRttMs

    val totalThroughputKbps: Float
        get() = rxKbps + txKbps
}

/**
 * Aggregate metrics computed across the active telemetry rolling window.
 */
data class TunnelTelemetrySummary(
    val latestLatencyMs: Long? = null,
    val avgLatencyMs: Long? = null,
    val peakLatencyMs: Long? = null,
    val latestRxKbps: Float = 0f,
    val latestTxKbps: Float = 0f,
    val peakRxKbps: Float = 0f,
    val peakTxKbps: Float = 0f,
    val sessionRxBytes: Long = 0L,
    val sessionTxBytes: Long = 0L,
    val trafficSupported: Boolean = true,
    val sampleCount: Int = 0
) {
    val totalSessionBytes: Long
        get() = sessionRxBytes + sessionTxBytes
}

fun interface UidTrafficByteReader {
    fun readUidBytes(): Pair<Long, Long>
}

object AndroidUidTrafficReader : UidTrafficByteReader {
    override fun readUidBytes(): Pair<Long, Long> {
        val uid = Process.myUid()
        val rx = TrafficStats.getUidRxBytes(uid)
        val tx = TrafficStats.getUidTxBytes(uid)
        return rx to tx
    }
}

/**
 * Stateful real-time sampler tracking genuine per-UID network bandwidth via [TrafficStats]
 * alongside HTTP/WebSocket round-trip latency samples over a rolling time window.
 */
class TunnelBandwidthTracker(
    private val maxSamples: Int = DEFAULT_MAX_SAMPLES,
    private val byteReader: UidTrafficByteReader = AndroidUidTrafficReader
) {
    private val _history = mutableListOf<TunnelTelemetryPoint>()
    private var baselineRxBytes: Long? = null
    private var baselineTxBytes: Long? = null
    private var lastRxBytes: Long? = null
    private var lastTxBytes: Long? = null
    private var lastSampleMs: Long? = null
    private var trafficSupported: Boolean = true

    val history: List<TunnelTelemetryPoint>
        get() = _history.toList()

    fun sample(
        nowMs: Long = System.currentTimeMillis(),
        latencyMs: Long?,
        wsRttMs: Long? = null,
        reachable: Boolean = latencyMs != null || wsRttMs != null
    ): TunnelTelemetryPoint {
        val (rawRx, rawTx) = byteReader.readUidBytes()
        val supported = rawRx >= 0L && rawTx >= 0L
        trafficSupported = supported

        var rxKbps = 0f
        var txKbps = 0f

        if (supported) {
            if (baselineRxBytes == null) {
                baselineRxBytes = rawRx
                baselineTxBytes = rawTx
            }
            val prevRx = lastRxBytes
            val prevTx = lastTxBytes
            val prevTs = lastSampleMs
            if (prevRx != null && prevTx != null && prevTs != null) {
                val dtSeconds = ((nowMs - prevTs).coerceAtLeast(250L)) / 1000.0
                val deltaRx = (rawRx - prevRx).coerceAtLeast(0L)
                val deltaTx = (rawTx - prevTx).coerceAtLeast(0L)
                rxKbps = ((deltaRx / 1024.0) / dtSeconds).toFloat().coerceAtLeast(0f)
                txKbps = ((deltaTx / 1024.0) / dtSeconds).toFloat().coerceAtLeast(0f)
            }
            lastRxBytes = rawRx
            lastTxBytes = rawTx
        }

        lastSampleMs = nowMs

        val point = TunnelTelemetryPoint(
            timestampMs = nowMs,
            latencyMs = latencyMs,
            wsRttMs = wsRttMs,
            rxKbps = rxKbps,
            txKbps = txKbps,
            totalRxBytes = if (supported) (rawRx - (baselineRxBytes ?: rawRx)).coerceAtLeast(0L) else 0L,
            totalTxBytes = if (supported) (rawTx - (baselineTxBytes ?: rawTx)).coerceAtLeast(0L) else 0L,
            reachable = reachable
        )

        _history.add(point)
        while (_history.size > maxSamples) {
            _history.removeAt(0)
        }
        return point
    }

    fun summary(): TunnelTelemetrySummary {
        if (_history.isEmpty()) {
            return TunnelTelemetrySummary(trafficSupported = trafficSupported)
        }
        val latest = _history.last()
        val latencies = _history.mapNotNull { it.effectiveLatencyMs }
        val avgLatency = if (latencies.isNotEmpty()) {
            (latencies.sum().toDouble() / latencies.size).roundToInt().toLong()
        } else {
            null
        }
        val peakLatency = latencies.maxOrNull()
        val peakRx = _history.maxOfOrNull { it.rxKbps } ?: 0f
        val peakTx = _history.maxOfOrNull { it.txKbps } ?: 0f
        return TunnelTelemetrySummary(
            latestLatencyMs = latest.effectiveLatencyMs,
            avgLatencyMs = avgLatency,
            peakLatencyMs = peakLatency,
            latestRxKbps = latest.rxKbps,
            latestTxKbps = latest.txKbps,
            peakRxKbps = max(peakRx, latest.rxKbps),
            peakTxKbps = max(peakTx, latest.txKbps),
            sessionRxBytes = latest.totalRxBytes,
            sessionTxBytes = latest.totalTxBytes,
            trafficSupported = trafficSupported,
            sampleCount = _history.size
        )
    }

    fun reset() {
        _history.clear()
        baselineRxBytes = null
        baselineTxBytes = null
        lastRxBytes = null
        lastTxBytes = null
        lastSampleMs = null
    }

    companion object {
        const val DEFAULT_MAX_SAMPLES = 36

        fun formatRateKbps(kbps: Float): String {
            val safe = kbps.coerceAtLeast(0f)
            return when {
                safe >= 1024f -> String.format(Locale.US, "%.2f MB/s", safe / 1024f)
                safe >= 100f -> String.format(Locale.US, "%.0f KB/s", safe)
                else -> String.format(Locale.US, "%.1f KB/s", safe)
            }
        }

        fun formatBytesCompact(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe >= 1_073_741_824L -> String.format(Locale.US, "%.2f GB", safe / 1_073_741_824.0)
                safe >= 1_048_576L -> String.format(Locale.US, "%.2f MB", safe / 1_048_576.0)
                safe >= 1_024L -> String.format(Locale.US, "%.1f KB", safe / 1_024.0)
                else -> "$safe B"
            }
        }

        fun formatClockTime(timestampMs: Long): String {
            val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
            return fmt.format(Date(timestampMs))
        }
    }
}
