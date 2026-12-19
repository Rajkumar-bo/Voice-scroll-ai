package com.example.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.roundToInt

enum class GestureMacroStepType(val id: String, val label: String) {
    TAP("tap", "Tap"),
    DOUBLE_TAP("double_tap", "Double Tap"),
    LONG_PRESS("long_press", "Long Press"),
    SWIPE("swipe", "Swipe"),
    MULTI_TOUCH("multi_touch", "Multi-Point");

    companion object {
        fun fromId(raw: String?): GestureMacroStepType {
            val clean = raw?.trim()?.lowercase().orEmpty()
            return when (clean) {
                "multipoint", "multi-touch", "multi_point", "chord", "pinch", "custom_path" -> MULTI_TOUCH
                else -> entries.firstOrNull { it.id == clean } ?: TAP
            }
        }
    }
}

data class NormalizedTouchPoint(
    val x: Float,
    val y: Float
)

/**
 * Resolution-independent single pointer stroke within a multi-point / multi-finger step.
 * [startTimeOffsetMs] defines when this finger touches down relative to step start.
 */
data class NormalizedGestureStroke(
    val points: List<NormalizedTouchPoint>,
    val startTimeOffsetMs: Long = 0L,
    val durationMs: Long = 280L,
    val pointerLabel: String = ""
) {
    fun effectiveEndOffsetMs(): Long =
        startTimeOffsetMs.coerceIn(0L, 15_000L) + durationMs.coerceIn(40L, 10_000L)
}

/**
 * Resolution-independent single step in a recorded multi-tap/swipe/multi-point touch gesture macro.
 * All coordinates are normalized to [0f, 1f] so macros replay accurately across display sizes
 * and orientations.
 */
data class GestureMacroStep(
    val index: Int,
    val type: GestureMacroStepType,
    val delayBeforeMs: Long = 0L,
    val durationMs: Long = 85L,
    val startXNorm: Float,
    val startYNorm: Float,
    val endXNorm: Float = startXNorm,
    val endYNorm: Float = startYNorm,
    val pointsNorm: List<NormalizedTouchPoint> = emptyList(),
    val strokes: List<NormalizedGestureStroke> = emptyList(),
    val label: String = ""
) {
    fun resolvedStrokes(): List<NormalizedGestureStroke> {
        if (strokes.isNotEmpty()) {
            return strokes.filter { it.points.isNotEmpty() }
        }
        val pts = when {
            pointsNorm.isNotEmpty() -> pointsNorm
            type == GestureMacroStepType.SWIPE -> listOf(
                NormalizedTouchPoint(startXNorm, startYNorm),
                NormalizedTouchPoint(endXNorm, endYNorm)
            )
            else -> listOf(NormalizedTouchPoint(startXNorm, startYNorm))
        }
        return listOf(
            NormalizedGestureStroke(
                points = pts,
                startTimeOffsetMs = 0L,
                durationMs = durationMs.coerceIn(40L, 10_000L)
            )
        )
    }

    fun strokeCount(): Int = resolvedStrokes().size

    fun effectiveDurationMs(): Long {
        if (type == GestureMacroStepType.MULTI_TOUCH && strokes.isNotEmpty()) {
            val maxStrokeEnd = strokes.maxOfOrNull { it.effectiveEndOffsetMs() } ?: durationMs
            return maxOf(durationMs, maxStrokeEnd).coerceIn(40L, 25_000L)
        }
        return durationMs.coerceIn(40L, 10_000L)
    }

    fun displayLabel(): String {
        if (label.isNotBlank()) return label
        val px = (startXNorm * 100f).roundToInt()
        val py = (startYNorm * 100f).roundToInt()
        return when (type) {
            GestureMacroStepType.TAP -> "Tap #$index ($px%, $py%)"
            GestureMacroStepType.DOUBLE_TAP -> "2x Tap #$index ($px%, $py%)"
            GestureMacroStepType.LONG_PRESS -> "Hold #$index (${durationMs}ms)"
            GestureMacroStepType.SWIPE -> {
                val ex = (endXNorm * 100f).roundToInt()
                val ey = (endYNorm * 100f).roundToInt()
                "Swipe #$index ($px%,$py% -> $ex%,$ey%)"
            }
            GestureMacroStepType.MULTI_TOUCH -> {
                val resolved = resolvedStrokes()
                val totalPts = resolved.sumOf { it.points.size }
                val hasMotion = resolved.any { it.points.size >= 2 }
                val kind = if (resolved.size >= 2) "${resolved.size}-Finger" else "$totalPts-Pt"
                val verb = if (hasMotion) "Path" else "Chord"
                "Multi-Point #$index ($kind $verb, ${effectiveDurationMs()}ms)"
            }
        }
    }
}

data class GestureMacro(
    val id: String = "gmacro_${UUID.randomUUID().toString().replace("-", "").take(12)}",
    val name: String,
    val description: String = "",
    val targetPackage: String = "",
    val tags: List<String> = emptyList(),
    val voiceTriggerPhrase: String = "",
    val steps: List<GestureMacroStep>,
    val repeatCount: Int = 1,
    val speedMultiplier: Float = 1.0f,
    val syncedToCloud: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val totalDurationMs: Long
        get() = steps.sumOf { it.delayBeforeMs.coerceAtLeast(0L) + it.effectiveDurationMs() }

    fun compactSummary(): String {
        val multiCount = steps.count { it.type == GestureMacroStepType.MULTI_TOUCH }
        val tapCount = steps.count { it.type == GestureMacroStepType.TAP || it.type == GestureMacroStepType.DOUBLE_TAP }
        val holdCount = steps.count { it.type == GestureMacroStepType.LONG_PRESS }
        val swipeCount = steps.count { it.type == GestureMacroStepType.SWIPE }
        val parts = buildList {
            if (multiCount > 0) add("$multiCount multi-pt")
            if (tapCount > 0) add("$tapCount tap${if (tapCount == 1) "" else "s"}")
            if (holdCount > 0) add("$holdCount hold${if (holdCount == 1) "" else "s"}")
            if (swipeCount > 0) add("$swipeCount swipe${if (swipeCount == 1) "" else "s"}")
        }
        val detail = if (parts.isNotEmpty()) parts.joinToString(", ") else "${steps.size} steps"
        return "$detail • ${totalDurationMs}ms"
    }
}

enum class GestureStepExecutionStatus(val label: String) {
    PENDING("Queued"),
    WAITING_DELAY("Delay"),
    EXECUTING("Running"),
    SUCCEEDED("Done"),
    FAILED("Failed"),
    CANCELLED("Stopped")
}

data class GestureStepTelemetry(
    val stepIndex: Int,
    val type: GestureMacroStepType,
    val label: String,
    val status: GestureStepExecutionStatus = GestureStepExecutionStatus.PENDING,
    val delayBeforeMs: Long = 0L,
    val targetDurationMs: Long = 85L,
    val actualDurationMs: Long = 0L,
    val startXNorm: Float = 0.5f,
    val startYNorm: Float = 0.5f,
    val endXNorm: Float = 0.5f,
    val endYNorm: Float = 0.5f,
    val pointsNorm: List<NormalizedTouchPoint> = emptyList(),
    val strokes: List<NormalizedGestureStroke> = emptyList(),
    val errorMessage: String? = null
) {
    fun resolvedStrokes(): List<NormalizedGestureStroke> {
        if (strokes.isNotEmpty()) return strokes.filter { it.points.isNotEmpty() }
        val pts = when {
            pointsNorm.isNotEmpty() -> pointsNorm
            type == GestureMacroStepType.SWIPE -> listOf(
                NormalizedTouchPoint(startXNorm, startYNorm),
                NormalizedTouchPoint(endXNorm, endYNorm)
            )
            else -> listOf(NormalizedTouchPoint(startXNorm, startYNorm))
        }
        return listOf(NormalizedGestureStroke(points = pts, startTimeOffsetMs = 0L, durationMs = targetDurationMs))
    }
}

data class GestureMacroRunRecord(
    val runId: String = "grun_${UUID.randomUUID().toString().replace("-", "").take(10)}",
    val macroId: String,
    val macroName: String,
    val succeeded: Boolean,
    val executedSteps: Int,
    val totalSteps: Int,
    val repeatsCompleted: Int,
    val totalRepeats: Int,
    val backendUsed: String,
    val durationMs: Long,
    val timestampMs: Long = System.currentTimeMillis(),
    val failedStepIndex: Int? = null,
    val retryCount: Int = 0,
    val retryReason: String = "",
    val message: String = ""
)

data class GestureMacroStats(
    val totalRuns: Int = 0,
    val successfulRuns: Int = 0,
    val failedRuns: Int = 0,
    val successRatePercent: Int = 0,
    val avgDurationMs: Long = 0L,
    val lastRunAtMs: Long? = null,
    val lastSucceeded: Boolean? = null
)

data class MacroBreakdownStat(
    val macroId: String,
    val macroName: String,
    val executions: Int,
    val successCount: Int,
    val failureCount: Int,
    val successRatePercent: Int,
    val avgLatencyMs: Long
)

data class BackendBreakdownStat(
    val backendId: String,
    val backendLabel: String,
    val executions: Int,
    val successCount: Int,
    val failureCount: Int,
    val avgLatencyMs: Long
)

data class MacroExecutionAnalytics(
    val totalExecutions: Int = 0,
    val successfulExecutions: Int = 0,
    val failedExecutions: Int = 0,
    val successRatePercent: Int = 0,
    val failureRatePercent: Int = 0,
    val avgLatencyMs: Long = 0L,
    val minLatencyMs: Long = 0L,
    val maxLatencyMs: Long = 0L,
    val p95LatencyMs: Long = 0L,
    val totalStepsExecuted: Int = 0,
    val chronologicalRuns: List<GestureMacroRunRecord> = emptyList(),
    val macroBreakdowns: List<MacroBreakdownStat> = emptyList(),
    val backendBreakdowns: List<BackendBreakdownStat> = emptyList()
)

data class GestureMacroPlaybackState(
    val isPlaying: Boolean = false,
    val activeMacroId: String? = null,
    val activeMacroName: String = "",
    val currentRepeat: Int = 0,
    val totalRepeats: Int = 0,
    val currentStepIndex: Int = 0,
    val totalSteps: Int = 0,
    val backendUsed: String = "",
    val speedMultiplier: Float = 1.0f,
    val startedAtMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val stepStatuses: List<GestureStepTelemetry> = emptyList(),
    val statusMessage: String? = null,
    val lastSuccess: Boolean? = null,
    val retryAttempt: Int = 0,
    val maxRetries: Int = 0,
    val retryReason: String? = null
)

data class GestureMacroPlaybackResult(
    val success: Boolean,
    val macroId: String,
    val macroName: String,
    val executedSteps: Int,
    val totalSteps: Int,
    val repeatsCompleted: Int,
    val backendUsed: String,
    val durationMs: Long,
    val retryCount: Int = 0,
    val retryReason: String = "",
    val message: String
)

object GestureMacroCodec {

    const val MAX_STEPS = 30
    const val MAX_POINTS_PER_STEP = 20
    const val MAX_STROKES_PER_STEP = 10
    const val MAX_MACROS = 50
    const val MAX_RUN_HISTORY = 60
    private val VALID_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")

    fun computeStats(records: List<GestureMacroRunRecord>, macroId: String? = null): GestureMacroStats {
        val scoped = if (macroId.isNullOrBlank()) records else records.filter { it.macroId == macroId }
        if (scoped.isEmpty()) return GestureMacroStats()
        val total = scoped.size
        val passed = scoped.count { it.succeeded }
        val failed = total - passed
        val rate = ((passed * 100f) / total.coerceAtLeast(1)).roundToInt().coerceIn(0, 100)
        val avgDur = scoped.map { it.durationMs.coerceAtLeast(0L) }.average().toLong()
        val latest = scoped.maxByOrNull { it.timestampMs }
        return GestureMacroStats(
            totalRuns = total,
            successfulRuns = passed,
            failedRuns = failed,
            successRatePercent = rate,
            avgDurationMs = avgDur,
            lastRunAtMs = latest?.timestampMs,
            lastSucceeded = latest?.succeeded
        )
    }

    fun computeAnalytics(
        records: List<GestureMacroRunRecord>,
        lastN: Int? = null,
        startTimeMs: Long? = null,
        endTimeMs: Long? = null
    ): MacroExecutionAnalytics {
        val sortedNewestFirst = records
            .filter { record ->
                val afterStart = startTimeMs == null || record.timestampMs >= startTimeMs
                val beforeEnd = endTimeMs == null || record.timestampMs <= endTimeMs
                afterStart && beforeEnd
            }
            .sortedByDescending { it.timestampMs }
        val scoped = if (lastN != null && lastN > 0) sortedNewestFirst.take(lastN) else sortedNewestFirst
        if (scoped.isEmpty()) return MacroExecutionAnalytics()

        val total = scoped.size
        val passed = scoped.count { it.succeeded }
        val failed = total - passed
        val successPct = ((passed * 100f) / total.coerceAtLeast(1)).roundToInt().coerceIn(0, 100)
        val failPct = (100 - successPct).coerceIn(0, 100)

        val latencies = scoped.map { it.durationMs.coerceAtLeast(1L) }.sorted()
        val avgLat = latencies.average().roundToInt().toLong()
        val minLat = latencies.first()
        val maxLat = latencies.last()
        val p95Index = ((latencies.size - 1) * 0.95f).roundToInt().coerceIn(0, latencies.lastIndex)
        val p95Lat = latencies[p95Index]
        val totalSteps = scoped.sumOf { it.executedSteps.coerceAtLeast(0) }

        val macroBreakdowns = scoped
            .groupBy { it.macroId.ifBlank { it.macroName } }
            .map { (key, group) ->
                val count = group.size
                val ok = group.count { it.succeeded }
                val err = count - ok
                val pct = ((ok * 100f) / count.coerceAtLeast(1)).roundToInt().coerceIn(0, 100)
                val macroAvg = group.map { it.durationMs.coerceAtLeast(1L) }.average().roundToInt().toLong()
                val label = group.maxByOrNull { it.timestampMs }?.macroName.orEmpty().ifBlank { key }
                MacroBreakdownStat(
                    macroId = key,
                    macroName = label,
                    executions = count,
                    successCount = ok,
                    failureCount = err,
                    successRatePercent = pct,
                    avgLatencyMs = macroAvg
                )
            }
            .sortedWith(compareByDescending<MacroBreakdownStat> { it.executions }.thenBy { it.macroName })

        val backendBreakdowns = scoped
            .groupBy { it.backendUsed.trim().lowercase().ifBlank { "accessibility" } }
            .map { (backendId, group) ->
                val count = group.size
                val ok = group.count { it.succeeded }
                val err = count - ok
                val avg = group.map { it.durationMs.coerceAtLeast(1L) }.average().roundToInt().toLong()
                val label = when (backendId) {
                    "accessibility" -> "Accessibility"
                    "shizuku_adb" -> "Shizuku ADB"
                    "none" -> "No Backend"
                    else -> backendId.replace('_', ' ').replaceFirstChar { it.uppercase() }
                }
                BackendBreakdownStat(
                    backendId = backendId,
                    backendLabel = label,
                    executions = count,
                    successCount = ok,
                    failureCount = err,
                    avgLatencyMs = avg
                )
            }
            .sortedByDescending { it.executions }

        return MacroExecutionAnalytics(
            totalExecutions = total,
            successfulExecutions = passed,
            failedExecutions = failed,
            successRatePercent = successPct,
            failureRatePercent = failPct,
            avgLatencyMs = avgLat,
            minLatencyMs = minLat,
            maxLatencyMs = maxLat,
            p95LatencyMs = p95Lat,
            totalStepsExecuted = totalSteps,
            chronologicalRuns = scoped.sortedBy { it.timestampMs },
            macroBreakdowns = macroBreakdowns,
            backendBreakdowns = backendBreakdowns
        )
    }

    fun encodeRunHistoryJson(records: List<GestureMacroRunRecord>): String {
        val arr = JSONArray()
        records.take(MAX_RUN_HISTORY).forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("runId", r.runId)
                    put("macroId", r.macroId)
                    put("macroName", r.macroName.take(80))
                    put("succeeded", r.succeeded)
                    put("executedSteps", r.executedSteps)
                    put("totalSteps", r.totalSteps)
                    put("repeatsCompleted", r.repeatsCompleted)
                    put("totalRepeats", r.totalRepeats)
                    put("backendUsed", r.backendUsed.take(32))
                    put("durationMs", r.durationMs.coerceAtLeast(0L))
                    put("timestampMs", r.timestampMs)
                    if (r.failedStepIndex != null) put("failedStepIndex", r.failedStepIndex)
                    if (r.retryCount > 0) put("retryCount", r.retryCount)
                    if (r.retryReason.isNotBlank()) put("retryReason", r.retryReason.take(120))
                    if (r.message.isNotBlank()) put("message", r.message.take(240))
                }
            )
        }
        return arr.toString()
    }

    fun decodeRunHistoryJson(raw: String): List<GestureMacroRunRecord> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length().coerceAtMost(MAX_RUN_HISTORY)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val macroId = obj.optString("macroId").trim()
                    val macroName = obj.optString("macroName").trim()
                    if (macroId.isEmpty() || macroName.isEmpty()) continue
                    add(
                        GestureMacroRunRecord(
                            runId = obj.optString("runId").ifBlank { "grun_${UUID.randomUUID().toString().replace("-", "").take(10)}" },
                            macroId = macroId,
                            macroName = macroName,
                            succeeded = obj.optBoolean("succeeded", false),
                            executedSteps = obj.optInt("executedSteps", 0).coerceAtLeast(0),
                            totalSteps = obj.optInt("totalSteps", 0).coerceAtLeast(0),
                            repeatsCompleted = obj.optInt("repeatsCompleted", 0).coerceAtLeast(0),
                            totalRepeats = obj.optInt("totalRepeats", 1).coerceAtLeast(1),
                            backendUsed = obj.optString("backendUsed", "accessibility"),
                            durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
                            timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
                            failedStepIndex = if (obj.has("failedStepIndex")) obj.optInt("failedStepIndex") else null,
                            retryCount = obj.optInt("retryCount", 0).coerceIn(0, 3),
                            retryReason = obj.optString("retryReason", ""),
                            message = obj.optString("message", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun sanitizeMacroId(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        return if (VALID_ID_REGEX.matches(clean)) clean
        else "gmacro_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    }

    fun encodeStepsJson(steps: List<GestureMacroStep>): String {
        val arr = JSONArray()
        steps.take(MAX_STEPS).forEachIndexed { idx, step ->
            val obj = JSONObject().apply {
                put("i", idx + 1)
                put("t", step.type.id)
                put("d", step.delayBeforeMs.coerceIn(0L, 30_000L))
                put("dur", step.durationMs.coerceIn(40L, 10_000L))
                put("sx", round4(step.startXNorm.coerceIn(0f, 1f)))
                put("sy", round4(step.startYNorm.coerceIn(0f, 1f)))
                put("ex", round4(step.endXNorm.coerceIn(0f, 1f)))
                put("ey", round4(step.endYNorm.coerceIn(0f, 1f)))
                if (step.label.isNotBlank()) put("l", step.label.trim().take(48))
                if (step.pointsNorm.size >= 2) {
                    val pts = JSONArray()
                    step.pointsNorm.take(MAX_POINTS_PER_STEP).forEach { pt ->
                        pts.put(JSONArray().put(round4(pt.x.coerceIn(0f, 1f))).put(round4(pt.y.coerceIn(0f, 1f))))
                    }
                    put("p", pts)
                }
                if (step.strokes.isNotEmpty()) {
                    val skArr = JSONArray()
                    step.strokes.take(MAX_STROKES_PER_STEP).forEach { stroke ->
                        if (stroke.points.isEmpty()) return@forEach
                        skArr.put(
                            JSONObject().apply {
                                val pts = JSONArray()
                                stroke.points.take(MAX_POINTS_PER_STEP).forEach { pt ->
                                    pts.put(JSONArray().put(round4(pt.x.coerceIn(0f, 1f))).put(round4(pt.y.coerceIn(0f, 1f))))
                                }
                                put("pts", pts)
                                if (stroke.startTimeOffsetMs > 0L) put("so", stroke.startTimeOffsetMs.coerceIn(0L, 15_000L))
                                put("dur", stroke.durationMs.coerceIn(40L, 10_000L))
                                if (stroke.pointerLabel.isNotBlank()) put("lbl", stroke.pointerLabel.trim().take(24))
                            }
                        )
                    }
                    if (skArr.length() > 0) put("sk", skArr)
                }
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decodeStepsJson(raw: String): List<GestureMacroStep> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length().coerceAtMost(MAX_STEPS)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val sx = obj.optDouble("sx", obj.optDouble("x", 0.5)).toFloat().coerceIn(0f, 1f)
                    val sy = obj.optDouble("sy", obj.optDouble("y", 0.5)).toFloat().coerceIn(0f, 1f)
                    val ex = obj.optDouble("ex", sx.toDouble()).toFloat().coerceIn(0f, 1f)
                    val ey = obj.optDouble("ey", sy.toDouble()).toFloat().coerceIn(0f, 1f)
                    val pts = decodePointArray(obj.optJSONArray("p"), sx, sy)
                    val defaultDur = obj.optLong("dur", obj.optLong("duration_ms", 85L)).coerceIn(40L, 10_000L)
                    val strokes = decodeStrokeArray(obj.optJSONArray("sk") ?: obj.optJSONArray("strokes"), defaultDur)
                    add(
                        GestureMacroStep(
                            index = obj.optInt("i", size + 1).coerceAtLeast(1),
                            type = GestureMacroStepType.fromId(obj.optString("t", obj.optString("type", "tap"))),
                            delayBeforeMs = obj.optLong("d", obj.optLong("delay_ms", 0L)).coerceIn(0L, 30_000L),
                            durationMs = defaultDur,
                            startXNorm = sx,
                            startYNorm = sy,
                            endXNorm = ex,
                            endYNorm = ey,
                            pointsNorm = pts,
                            strokes = strokes,
                            label = obj.optString("l", obj.optString("label", "")).trim().take(60)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun decodePointArray(
        ptsArr: JSONArray?,
        fallbackX: Float = 0.5f,
        fallbackY: Float = 0.5f
    ): List<NormalizedTouchPoint> {
        if (ptsArr == null) return emptyList()
        return buildList {
            for (j in 0 until ptsArr.length().coerceAtMost(MAX_POINTS_PER_STEP)) {
                val pair = ptsArr.optJSONArray(j)
                if (pair != null && pair.length() >= 2) {
                    add(
                        NormalizedTouchPoint(
                            x = pair.optDouble(0, fallbackX.toDouble()).toFloat().coerceIn(0f, 1f),
                            y = pair.optDouble(1, fallbackY.toDouble()).toFloat().coerceIn(0f, 1f)
                        )
                    )
                } else {
                    val ptObj = ptsArr.optJSONObject(j)
                    if (ptObj != null && ptObj.has("x") && ptObj.has("y")) {
                        add(
                            NormalizedTouchPoint(
                                x = ptObj.optDouble("x", fallbackX.toDouble()).toFloat().coerceIn(0f, 1f),
                                y = ptObj.optDouble("y", fallbackY.toDouble()).toFloat().coerceIn(0f, 1f)
                            )
                        )
                    }
                }
            }
        }
    }

    private fun decodeStrokeArray(skArr: JSONArray?, fallbackDurMs: Long): List<NormalizedGestureStroke> {
        if (skArr == null) return emptyList()
        return buildList {
            for (k in 0 until skArr.length().coerceAtMost(MAX_STROKES_PER_STEP)) {
                val sObj = skArr.optJSONObject(k) ?: continue
                val ptsArr = sObj.optJSONArray("pts")
                    ?: sObj.optJSONArray("pointsNorm")
                    ?: sObj.optJSONArray("points")
                val sPts = decodePointArray(ptsArr)
                if (sPts.isEmpty()) continue
                add(
                    NormalizedGestureStroke(
                        points = sPts,
                        startTimeOffsetMs = sObj.optLong(
                            "so",
                            sObj.optLong("startTimeOffsetMs", sObj.optLong("start_time_ms", 0L))
                        ).coerceIn(0L, 15_000L),
                        durationMs = sObj.optLong(
                            "dur",
                            sObj.optLong("durationMs", sObj.optLong("duration_ms", fallbackDurMs))
                        ).coerceIn(40L, 10_000L),
                        pointerLabel = sObj.optString("lbl", sObj.optString("pointerLabel", "")).trim().take(24)
                    )
                )
            }
        }
    }

    const val MAX_TAGS_PER_MACRO = 8
    const val MAX_TAG_LENGTH = 28
    const val MAX_VOICE_PHRASE_LENGTH = 60
    const val EXPORT_FORMAT_ID = "remote_mcp_gesture_macros"
    const val EXPORT_SCHEMA_VERSION = 1

    fun sanitizeVoicePhrase(raw: String): String {
        return raw.trim()
            .replace(Regex("\\s+"), " ")
            .take(MAX_VOICE_PHRASE_LENGTH)
    }

    val DEFAULT_SUGGESTED_TAGS: List<String> = listOf(
        "Gaming",
        "Social",
        "Productivity",
        "Navigation",
        "Testing",
        "Shopping"
    )

    fun sanitizeTag(raw: String): String {
        val collapsed = raw.trim()
            .removePrefix("#")
            .replace(Regex("\\s+"), " ")
            .trim()
        return collapsed.take(MAX_TAG_LENGTH)
    }

    fun sanitizeTags(raw: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        for (item in raw) {
            val clean = sanitizeTag(item)
            if (clean.isEmpty()) continue
            val key = clean.lowercase()
            if (seen.add(key)) {
                result.add(clean)
                if (result.size >= MAX_TAGS_PER_MACRO) break
            }
        }
        return result
    }

    /**
     * Returns all distinct tags across [macros] paired with their usage count, sorted by
     * frequency descending then alphabetically.
     */
    fun collectLibraryTags(macros: List<GestureMacro>): List<Pair<String, Int>> {
        val canonicalByLower = LinkedHashMap<String, String>()
        val counts = LinkedHashMap<String, Int>()
        macros.forEach { macro ->
            macro.tags.forEach { raw ->
                val clean = sanitizeTag(raw)
                if (clean.isNotEmpty()) {
                    val key = clean.lowercase()
                    canonicalByLower.putIfAbsent(key, clean)
                    counts[key] = (counts[key] ?: 0) + 1
                }
            }
        }
        return counts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { (key, count) -> (canonicalByLower[key] ?: key) to count }
    }

    fun matchesFilter(
        macro: GestureMacro,
        query: String,
        selectedTag: String?
    ): Boolean {
        if (!selectedTag.isNullOrBlank()) {
            if (selectedTag == "__UNTAGGED__") {
                if (macro.tags.isNotEmpty()) return false
            } else {
                val hasTag = macro.tags.any { it.equals(selectedTag, ignoreCase = true) }
                if (!hasTag) return false
            }
        }
        val cleanQuery = query.trim().lowercase()
        if (cleanQuery.isEmpty()) return true
        return macro.name.lowercase().contains(cleanQuery) ||
            macro.description.lowercase().contains(cleanQuery) ||
            macro.targetPackage.lowercase().contains(cleanQuery) ||
            macro.voiceTriggerPhrase.lowercase().contains(cleanQuery) ||
            macro.tags.any { it.lowercase().contains(cleanQuery) } ||
            macro.steps.any { it.displayLabel().lowercase().contains(cleanQuery) }
    }

    fun encodeMacroListJson(macros: List<GestureMacro>): String {
        val arr = JSONArray()
        macros.take(MAX_MACROS).forEach { macro ->
            arr.put(
                JSONObject().apply {
                    put("id", sanitizeMacroId(macro.id))
                    put("name", macro.name.trim().take(80))
                    put("description", macro.description.trim().take(300))
                    put("targetPackage", macro.targetPackage.trim().take(120))
                    put("tags", JSONArray().apply { sanitizeTags(macro.tags).forEach { put(it) } })
                    val cleanVoice = sanitizeVoicePhrase(macro.voiceTriggerPhrase)
                    if (cleanVoice.isNotEmpty()) put("voiceTriggerPhrase", cleanVoice)
                    put("stepsJson", encodeStepsJson(macro.steps))
                    put("repeatCount", macro.repeatCount.coerceIn(1, 10))
                    put("speedMultiplier", round4(macro.speedMultiplier.coerceIn(0.25f, 3.0f)))
                    put("syncedToCloud", macro.syncedToCloud)
                    put("createdAtMs", macro.createdAtMs)
                    put("updatedAtMs", macro.updatedAtMs)
                }
            )
        }
        return arr.toString()
    }

    fun decodeMacroListJson(raw: String): List<GestureMacro> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length().coerceAtMost(MAX_MACROS)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim().take(80)
                    val steps = decodeStepsJson(obj.optString("stepsJson"))
                    if (name.isBlank() || steps.isEmpty()) continue
                    val tags = parseTagsJsonArray(obj.optJSONArray("tags"))
                    add(
                        GestureMacro(
                            id = sanitizeMacroId(obj.optString("id")),
                            name = name,
                            description = obj.optString("description").trim().take(300),
                            targetPackage = obj.optString("targetPackage").trim().take(120),
                            tags = tags,
                            voiceTriggerPhrase = sanitizeVoicePhrase(obj.optString("voiceTriggerPhrase", "")),
                            steps = steps,
                            repeatCount = obj.optInt("repeatCount", 1).coerceIn(1, 10),
                            speedMultiplier = obj.optDouble("speedMultiplier", 1.0).toFloat().coerceIn(0.25f, 3.0f),
                            syncedToCloud = obj.optBoolean("syncedToCloud", false),
                            createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                            updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Produces a human-readable, versioned shareable JSON backup bundle for one or more macros.
     */
    fun encodeShareableExportJson(
        macros: List<GestureMacro>,
        appVersion: String = ""
    ): String {
        val root = JSONObject().apply {
            put("format", EXPORT_FORMAT_ID)
            put("schemaVersion", EXPORT_SCHEMA_VERSION)
            put("exportedAtMs", System.currentTimeMillis())
            if (appVersion.isNotBlank()) put("appVersion", appVersion)
            put("macroCount", macros.size)
            val macrosArr = JSONArray()
            macros.take(MAX_MACROS).forEach { macro ->
                macrosArr.put(
                    JSONObject().apply {
                        put("id", sanitizeMacroId(macro.id))
                        put("name", macro.name.trim().take(80))
                        put("description", macro.description.trim().take(300))
                        put("targetPackage", macro.targetPackage.trim().take(120))
                        put("tags", JSONArray().apply { sanitizeTags(macro.tags).forEach { put(it) } })
                        val cleanVoice = sanitizeVoicePhrase(macro.voiceTriggerPhrase)
                        if (cleanVoice.isNotEmpty()) put("voiceTriggerPhrase", cleanVoice)
                        put("repeatCount", macro.repeatCount.coerceIn(1, 10))
                        put("speedMultiplier", round4(macro.speedMultiplier.coerceIn(0.25f, 3.0f)))
                        put("totalDurationMs", macro.totalDurationMs)
                        val stepsArr = JSONArray()
                        macro.steps.take(MAX_STEPS).forEachIndexed { idx, st ->
                            stepsArr.put(
                                JSONObject().apply {
                                    put("index", idx + 1)
                                    put("type", st.type.id)
                                    put("delayBeforeMs", st.delayBeforeMs.coerceIn(0L, 30_000L))
                                    put("durationMs", st.durationMs.coerceIn(40L, 10_000L))
                                    put("startXNorm", round4(st.startXNorm.coerceIn(0f, 1f)))
                                    put("startYNorm", round4(st.startYNorm.coerceIn(0f, 1f)))
                                    put("endXNorm", round4(st.endXNorm.coerceIn(0f, 1f)))
                                    put("endYNorm", round4(st.endYNorm.coerceIn(0f, 1f)))
                                    if (st.label.isNotBlank()) put("label", st.label.trim().take(60))
                                    if (st.pointsNorm.isNotEmpty()) {
                                        val ptsArr = JSONArray()
                                        st.pointsNorm.take(MAX_POINTS_PER_STEP).forEach { pt ->
                                            ptsArr.put(
                                                JSONArray().apply {
                                                    put(round4(pt.x.coerceIn(0f, 1f)))
                                                    put(round4(pt.y.coerceIn(0f, 1f)))
                                                }
                                            )
                                        }
                                        put("pointsNorm", ptsArr)
                                    }
                                    if (st.strokes.isNotEmpty()) {
                                        val skArr = JSONArray()
                                        st.strokes.take(MAX_STROKES_PER_STEP).forEach { stroke ->
                                            if (stroke.points.isEmpty()) return@forEach
                                            skArr.put(
                                                JSONObject().apply {
                                                    put("startTimeOffsetMs", stroke.startTimeOffsetMs.coerceIn(0L, 15_000L))
                                                    put("durationMs", stroke.durationMs.coerceIn(40L, 10_000L))
                                                    if (stroke.pointerLabel.isNotBlank()) {
                                                        put("pointerLabel", stroke.pointerLabel.trim().take(24))
                                                    }
                                                    val ptsArr = JSONArray()
                                                    stroke.points.take(MAX_POINTS_PER_STEP).forEach { pt ->
                                                        ptsArr.put(
                                                            JSONArray().apply {
                                                                put(round4(pt.x.coerceIn(0f, 1f)))
                                                                put(round4(pt.y.coerceIn(0f, 1f)))
                                                            }
                                                        )
                                                    }
                                                    put("pointsNorm", ptsArr)
                                                }
                                            )
                                        }
                                        if (skArr.length() > 0) put("strokes", skArr)
                                    }
                                }
                            )
                        }
                        put("steps", stepsArr)
                    }
                )
            }
            put("macros", macrosArr)
        }
        return root.toString(2)
    }

    /**
     * Decodes a shareable JSON backup bundle, a raw JSON array of macros, or a single macro object.
     */
    fun decodeShareableImportJson(raw: String): List<GestureMacro> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        return runCatching {
            val candidates: List<JSONObject> = when {
                trimmed.startsWith("[") -> {
                    val arr = JSONArray(trimmed)
                    (0 until arr.length().coerceAtMost(MAX_MACROS)).mapNotNull { arr.optJSONObject(it) }
                }
                trimmed.startsWith("{") -> {
                    val obj = JSONObject(trimmed)
                    val nested = obj.optJSONArray("macros")
                    if (nested != null) {
                        (0 until nested.length().coerceAtMost(MAX_MACROS)).mapNotNull { nested.optJSONObject(it) }
                    } else {
                        listOf(obj)
                    }
                }
                else -> emptyList()
            }
            val now = System.currentTimeMillis()
            candidates.mapNotNull { obj ->
                val name = obj.optString("name").trim().take(80)
                if (name.isBlank()) return@mapNotNull null
                val steps = when {
                    obj.has("steps") && obj.optJSONArray("steps") != null ->
                        decodeReadableStepsArray(obj.optJSONArray("steps")!!)
                    obj.has("stepsJson") ->
                        decodeStepsJson(obj.optString("stepsJson"))
                    else -> emptyList()
                }
                if (steps.isEmpty()) return@mapNotNull null
                val tags = parseTagsJsonArray(obj.optJSONArray("tags"))
                GestureMacro(
                    id = sanitizeMacroId(obj.optString("id").takeIf { it.isNotBlank() }),
                    name = name,
                    description = obj.optString("description").trim().take(300),
                    targetPackage = obj.optString("targetPackage", obj.optString("target_package", "")).trim().take(120),
                    tags = tags,
                    voiceTriggerPhrase = sanitizeVoicePhrase(
                        obj.optString("voiceTriggerPhrase", obj.optString("voice_trigger_phrase", ""))
                    ),
                    steps = GestureMacroTimelineOps.reindex(steps),
                    repeatCount = obj.optInt("repeatCount", obj.optInt("repeat_count", 1)).coerceIn(1, 10),
                    speedMultiplier = obj.optDouble("speedMultiplier", obj.optDouble("speed_multiplier", 1.0))
                        .toFloat().coerceIn(0.25f, 3.0f),
                    syncedToCloud = false,
                    createdAtMs = now,
                    updatedAtMs = now
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun decodeReadableStepsArray(arr: JSONArray): List<GestureMacroStep> = buildList {
        for (i in 0 until arr.length().coerceAtMost(MAX_STEPS)) {
            val obj = arr.optJSONObject(i) ?: continue
            val sx = obj.optDouble("startXNorm", obj.optDouble("start_x_norm", obj.optDouble("sx", 0.5)))
                .toFloat().coerceIn(0f, 1f)
            val sy = obj.optDouble("startYNorm", obj.optDouble("start_y_norm", obj.optDouble("sy", 0.5)))
                .toFloat().coerceIn(0f, 1f)
            val ex = obj.optDouble("endXNorm", obj.optDouble("end_x_norm", obj.optDouble("ex", sx.toDouble())))
                .toFloat().coerceIn(0f, 1f)
            val ey = obj.optDouble("endYNorm", obj.optDouble("end_y_norm", obj.optDouble("ey", sy.toDouble())))
                .toFloat().coerceIn(0f, 1f)
            val pts = decodePointArray(obj.optJSONArray("pointsNorm") ?: obj.optJSONArray("p"), sx, sy)
            val parsedDuration = obj.optLong(
                "durationMs",
                obj.optLong("duration_ms", obj.optLong("dur", 85L))
            ).coerceIn(40L, 10_000L)
            val strokes = decodeStrokeArray(obj.optJSONArray("strokes") ?: obj.optJSONArray("sk"), parsedDuration)
            add(
                GestureMacroStep(
                    index = obj.optInt("index", obj.optInt("i", size + 1)).coerceAtLeast(1),
                    type = GestureMacroStepType.fromId(obj.optString("type", obj.optString("t", "tap"))),
                    delayBeforeMs = obj.optLong(
                        "delayBeforeMs",
                        obj.optLong("delay_before_ms", obj.optLong("d", 0L))
                    ).coerceIn(0L, 30_000L),
                    durationMs = parsedDuration,
                    startXNorm = sx,
                    startYNorm = sy,
                    endXNorm = ex,
                    endYNorm = ey,
                    pointsNorm = pts,
                    strokes = strokes,
                    label = obj.optString("label", obj.optString("l", "")).trim().take(60)
                )
            )
        }
    }

    private fun parseTagsJsonArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val raw = buildList {
            for (i in 0 until arr.length().coerceAtMost(MAX_TAGS_PER_MACRO * 2)) {
                val item = arr.optString(i, "")
                if (item.isNotBlank()) add(item)
            }
        }
        return sanitizeTags(raw)
    }

    fun fromFirestoreDoc(doc: GestureMacroDoc): GestureMacro? {
        val steps = decodeStepsJson(doc.stepsJson)
        val cleanName = doc.name.trim().take(80)
        if (cleanName.isBlank() || steps.isEmpty()) return null
        return GestureMacro(
            id = sanitizeMacroId(doc.id),
            name = cleanName,
            description = doc.description.trim().take(300),
            targetPackage = doc.targetPackage.trim().take(120),
            tags = sanitizeTags(doc.tags),
            voiceTriggerPhrase = sanitizeVoicePhrase(doc.voiceTriggerPhrase),
            steps = steps,
            repeatCount = doc.repeatCount.coerceIn(1, 10),
            speedMultiplier = doc.speedMultiplier.toFloat().coerceIn(0.25f, 3.0f),
            syncedToCloud = true,
            createdAtMs = doc.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
            updatedAtMs = doc.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
        )
    }

    fun toMcpJson(macro: GestureMacro): JSONObject = JSONObject().apply {
        put("id", macro.id)
        put("name", macro.name)
        if (macro.description.isNotBlank()) put("description", macro.description)
        if (macro.targetPackage.isNotBlank()) put("target_package", macro.targetPackage)
        if (macro.tags.isNotEmpty()) {
            put("tags", JSONArray().apply { sanitizeTags(macro.tags).forEach { put(it) } })
        }
        val cleanVoice = sanitizeVoicePhrase(macro.voiceTriggerPhrase)
        if (cleanVoice.isNotEmpty()) put("voice_trigger_phrase", cleanVoice)
        put("step_count", macro.steps.size)
        put("total_duration_ms", macro.totalDurationMs)
        put("repeat_count", macro.repeatCount)
        put("speed_multiplier", round4(macro.speedMultiplier))
        put("summary", macro.compactSummary())
        put("synced_to_cloud", macro.syncedToCloud)
        val stepsArr = JSONArray()
        macro.steps.forEach { st ->
            stepsArr.put(
                JSONObject().apply {
                    put("index", st.index)
                    put("type", st.type.id)
                    put("delay_before_ms", st.delayBeforeMs)
                    put("duration_ms", st.effectiveDurationMs())
                    put("start_x_norm", round4(st.startXNorm))
                    put("start_y_norm", round4(st.startYNorm))
                    put("end_x_norm", round4(st.endXNorm))
                    put("end_y_norm", round4(st.endYNorm))
                    put("stroke_count", st.strokeCount())
                    if (st.strokes.isNotEmpty()) {
                        val skArr = JSONArray()
                        st.strokes.forEach { sk ->
                            val pts = JSONArray()
                            sk.points.forEach { p ->
                                pts.put(JSONObject().put("x", round4(p.x)).put("y", round4(p.y)))
                            }
                            skArr.put(
                                JSONObject().apply {
                                    put("start_time_ms", sk.startTimeOffsetMs)
                                    put("duration_ms", sk.durationMs)
                                    if (sk.pointerLabel.isNotBlank()) put("pointer_label", sk.pointerLabel)
                                    put("points", pts)
                                }
                            )
                        }
                        put("strokes", skArr)
                    }
                    put("label", st.displayLabel())
                }
            )
        }
        put("steps", stepsArr)
    }

    private fun round4(v: Float): Double = (v * 10000.0).roundToInt() / 10000.0
}

/**
 * Pure, deterministic timeline editing transformations for recorded touch gesture macros.
 * Keeps step indices 1-based and consecutive and clamps timing fields to safe bounds.
 */
object GestureMacroTimelineOps {
    const val MIN_DELAY_MS = 0L
    const val MAX_DELAY_MS = 30_000L
    const val MIN_DURATION_MS = 40L
    const val MAX_DURATION_MS = 10_000L

    fun reindex(steps: List<GestureMacroStep>): List<GestureMacroStep> =
        steps.mapIndexed { idx, step -> step.copy(index = idx + 1) }

    fun moveStep(steps: List<GestureMacroStep>, fromIndex: Int, toIndex: Int): List<GestureMacroStep> {
        if (fromIndex !in steps.indices || toIndex !in steps.indices || fromIndex == toIndex) return steps
        val mutable = steps.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return reindex(mutable)
    }

    fun trimToRange(
        steps: List<GestureMacroStep>,
        startInclusive: Int,
        endInclusive: Int,
        zeroLeadingDelay: Boolean = true
    ): List<GestureMacroStep> {
        if (steps.isEmpty()) return steps
        val safeStart = startInclusive.coerceIn(0, steps.lastIndex)
        val safeEnd = endInclusive.coerceIn(safeStart, steps.lastIndex)
        val sliced = steps.subList(safeStart, safeEnd + 1).toMutableList()
        if (zeroLeadingDelay && sliced.isNotEmpty()) {
            sliced[0] = sliced[0].copy(delayBeforeMs = 0L)
        }
        return reindex(sliced)
    }

    fun deleteStep(steps: List<GestureMacroStep>, index: Int): List<GestureMacroStep> {
        if (steps.size <= 1 || index !in steps.indices) return steps
        val mutable = steps.toMutableList()
        mutable.removeAt(index)
        return reindex(mutable)
    }

    fun duplicateStep(steps: List<GestureMacroStep>, index: Int): List<GestureMacroStep> {
        if (index !in steps.indices || steps.size >= GestureMacroCodec.MAX_STEPS) return steps
        val source = steps[index]
        val copyDelay = if (source.delayBeforeMs < 80L) 180L else source.delayBeforeMs
        val duplicate = source.copy(delayBeforeMs = copyDelay)
        val mutable = steps.toMutableList()
        mutable.add(index + 1, duplicate)
        return reindex(mutable)
    }

    fun updateStepDelay(steps: List<GestureMacroStep>, index: Int, delayBeforeMs: Long): List<GestureMacroStep> {
        if (index !in steps.indices) return steps
        val clamped = delayBeforeMs.coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
        return steps.mapIndexed { i, step ->
            if (i == index) step.copy(delayBeforeMs = clamped) else step
        }
    }

    fun updateStepDuration(steps: List<GestureMacroStep>, index: Int, durationMs: Long): List<GestureMacroStep> {
        if (index !in steps.indices) return steps
        val clamped = durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
        return steps.mapIndexed { i, step ->
            if (i != index) {
                step
            } else if (step.strokes.isNotEmpty()) {
                val oldBase = step.effectiveDurationMs().coerceAtLeast(1L)
                val ratio = clamped.toFloat() / oldBase.toFloat()
                val scaledStrokes = step.strokes.map { stroke ->
                    stroke.copy(
                        startTimeOffsetMs = (stroke.startTimeOffsetMs * ratio).roundToInt().toLong().coerceIn(0L, 15_000L),
                        durationMs = (stroke.durationMs * ratio).roundToInt().toLong().coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
                    )
                }
                step.copy(durationMs = clamped, strokes = scaledStrokes)
            } else {
                step.copy(durationMs = clamped)
            }
        }
    }

    fun updateStepLabel(steps: List<GestureMacroStep>, index: Int, label: String): List<GestureMacroStep> {
        if (index !in steps.indices) return steps
        val clean = label.take(60)
        return steps.mapIndexed { i, step ->
            if (i == index) step.copy(label = clean) else step
        }
    }

    fun scaleAllDelays(steps: List<GestureMacroStep>, factor: Float): List<GestureMacroStep> =
        steps.mapIndexed { idx, step ->
            val scaled = (step.delayBeforeMs * factor).roundToInt().toLong()
                .coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
            step.copy(delayBeforeMs = if (idx == 0 && step.delayBeforeMs == 0L) 0L else scaled)
        }

    fun normalizeDelays(steps: List<GestureMacroStep>, delayMs: Long): List<GestureMacroStep> {
        val clamped = delayMs.coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
        return steps.mapIndexed { idx, step ->
            step.copy(delayBeforeMs = if (idx == 0) 0L else clamped)
        }
    }

    fun zeroLeadingDelay(steps: List<GestureMacroStep>): List<GestureMacroStep> {
        if (steps.isEmpty()) return steps
        return steps.mapIndexed { idx, step ->
            if (idx == 0) step.copy(delayBeforeMs = 0L) else step
        }
    }

    fun reverseOrder(steps: List<GestureMacroStep>): List<GestureMacroStep> =
        reindex(steps.reversed())
}
