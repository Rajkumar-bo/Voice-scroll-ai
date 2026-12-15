package com.example.service

import android.content.Context
import android.content.Intent
import com.example.data.AppStateRegistry
import com.example.data.GestureMacro
import com.example.data.GestureMacroPlaybackResult
import com.example.data.GestureMacroPlaybackState
import com.example.data.GestureMacroRunRecord
import com.example.data.GestureMacroStep
import com.example.data.GestureMacroStepType
import com.example.data.GestureStepExecutionStatus
import com.example.data.GestureStepTelemetry
import com.example.data.SettingsRepository
import com.example.shizuku.ShizukuAdbBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Replays recorded multi-tap & swipe GestureMacros on the live device display while streaming
 * real-time step-by-step telemetry (PENDING -> WAITING_DELAY -> EXECUTING -> SUCCEEDED/FAILED)
 * and recording persistent run history for live success-rate monitoring.
 */
object GestureMacroPlayer {

    private val cancelRequested = AtomicBoolean(false)

    fun requestStop() {
        cancelRequested.set(true)
        AppStateRegistry.updateGestureMacroPlayback {
            if (it.isPlaying) it.copy(statusMessage = "Stopping macro playback...") else it
        }
    }

    private fun buildInitialStepTelemetry(
        steps: List<GestureMacroStep>,
        speed: Float
    ): List<GestureStepTelemetry> {
        return steps.mapIndexed { idx, step ->
            GestureStepTelemetry(
                stepIndex = idx + 1,
                type = step.type,
                label = step.displayLabel(),
                status = GestureStepExecutionStatus.PENDING,
                delayBeforeMs = (step.delayBeforeMs / speed).toLong().coerceIn(0L, 10_000L),
                targetDurationMs = (step.durationMs / speed).toLong().coerceIn(45L, 5_000L),
                actualDurationMs = 0L,
                startXNorm = step.startXNorm,
                startYNorm = step.startYNorm,
                endXNorm = step.endXNorm,
                endYNorm = step.endYNorm,
                pointsNorm = step.pointsNorm
            )
        }
    }

    private suspend fun persistRunRecord(context: Context, record: GestureMacroRunRecord) {
        val updated = AppStateRegistry.recordGestureMacroRun(record)
        runCatching {
            withContext(Dispatchers.IO) {
                SettingsRepository(context.applicationContext).saveGestureMacroRunHistory(updated)
            }
        }
    }

    suspend fun play(
        context: Context,
        macro: GestureMacro,
        repeatOverride: Int? = null,
        speedOverride: Float? = null,
        launchTargetApp: Boolean = false
    ): GestureMacroPlaybackResult {
        val startMs = System.currentTimeMillis()
        val repeats = (repeatOverride ?: macro.repeatCount).coerceIn(1, 10)
        val speed = (speedOverride ?: macro.speedMultiplier).coerceIn(0.25f, 3.0f)

        if (macro.steps.isEmpty()) {
            return GestureMacroPlaybackResult(
                success = false,
                macroId = macro.id,
                macroName = macro.name,
                executedSteps = 0,
                totalSteps = 0,
                repeatsCompleted = 0,
                backendUsed = "none",
                durationMs = 1L,
                message = "Gesture macro '${macro.name}' has no recorded steps."
            )
        }

        val initialSteps = buildInitialStepTelemetry(macro.steps, speed)
        val a11y = RemoteControlAccessibilityService.instance
        val shizukuReady = ShizukuAdbBridge.state.value.isReadyForAdb
        if (a11y == null && !shizukuReady) {
            val msg = "Neither Remote MCP Accessibility Service nor Shizuku ADB is connected. Enable Accessibility or authorize Shizuku first."
            val failedSteps = initialSteps.mapIndexed { idx, st ->
                if (idx == 0) st.copy(status = GestureStepExecutionStatus.FAILED, errorMessage = "No input backend connected")
                else st.copy(status = GestureStepExecutionStatus.CANCELLED)
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            AppStateRegistry.updateGestureMacroPlayback {
                GestureMacroPlaybackState(
                    isPlaying = false,
                    activeMacroId = macro.id,
                    activeMacroName = macro.name,
                    currentRepeat = 1,
                    totalRepeats = repeats,
                    currentStepIndex = 0,
                    totalSteps = macro.steps.size,
                    backendUsed = "none",
                    speedMultiplier = speed,
                    startedAtMs = startMs,
                    elapsedMs = elapsed,
                    stepStatuses = failedSteps,
                    statusMessage = msg,
                    lastSuccess = false
                )
            }
            persistRunRecord(
                context,
                GestureMacroRunRecord(
                    macroId = macro.id,
                    macroName = macro.name,
                    succeeded = false,
                    executedSteps = 0,
                    totalSteps = macro.steps.size * repeats,
                    repeatsCompleted = 0,
                    totalRepeats = repeats,
                    backendUsed = "none",
                    durationMs = elapsed,
                    failedStepIndex = 1,
                    message = msg
                )
            )
            return GestureMacroPlaybackResult(
                success = false,
                macroId = macro.id,
                macroName = macro.name,
                executedSteps = 0,
                totalSteps = macro.steps.size * repeats,
                repeatsCompleted = 0,
                backendUsed = "none",
                durationMs = elapsed,
                message = msg
            )
        }

        val backend = if (a11y != null) "accessibility" else "shizuku_adb"
        val (screenW, screenH) = a11y?.getDisplayDimensions() ?: run {
            val dm = context.resources.displayMetrics
            dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
        }

        cancelRequested.set(false)
        var liveStepStatuses = initialSteps.toMutableList()

        AppStateRegistry.updateGestureMacroPlayback {
            GestureMacroPlaybackState(
                isPlaying = true,
                activeMacroId = macro.id,
                activeMacroName = macro.name,
                currentRepeat = 1,
                totalRepeats = repeats,
                currentStepIndex = 0,
                totalSteps = macro.steps.size,
                backendUsed = backend,
                speedMultiplier = speed,
                startedAtMs = startMs,
                elapsedMs = 0L,
                stepStatuses = liveStepStatuses.toList(),
                statusMessage = "Running '${macro.name}' (${macro.steps.size} steps × $repeats @ ${formatSpeed(speed)})...",
                lastSuccess = null
            )
        }

        var executedSteps = 0
        var repeatsCompleted = 0
        val totalPlannedSteps = macro.steps.size * repeats

        try {
            if (launchTargetApp && macro.targetPackage.isNotBlank()) {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(macro.targetPackage.trim())
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(launchIntent) }
                    delay(700L)
                }
            }

            for (repeat in 1..repeats) {
                if (cancelRequested.get()) break
                currentCoroutineContext().ensureActive()

                if (repeat > 1) {
                    delay((320f / speed).roundToInt().coerceIn(80, 1500).toLong())
                    liveStepStatuses = buildInitialStepTelemetry(macro.steps, speed).toMutableList()
                }

                for ((idx, step) in macro.steps.withIndex()) {
                    if (cancelRequested.get()) break
                    currentCoroutineContext().ensureActive()

                    val scaledDelay = (step.delayBeforeMs / speed).toLong().coerceIn(0L, 10_000L)
                    if (scaledDelay > 0L) {
                        liveStepStatuses[idx] = liveStepStatuses[idx].copy(
                            status = GestureStepExecutionStatus.WAITING_DELAY
                        )
                        AppStateRegistry.updateGestureMacroPlayback {
                            it.copy(
                                isPlaying = true,
                                currentRepeat = repeat,
                                totalRepeats = repeats,
                                currentStepIndex = idx + 1,
                                elapsedMs = System.currentTimeMillis() - startMs,
                                stepStatuses = liveStepStatuses.toList(),
                                statusMessage = "Pass $repeat/$repeats • Waiting ${scaledDelay}ms before Step ${idx + 1}/${macro.steps.size}"
                            )
                        }
                        delay(scaledDelay)
                    }

                    if (cancelRequested.get()) break

                    liveStepStatuses[idx] = liveStepStatuses[idx].copy(
                        status = GestureStepExecutionStatus.EXECUTING
                    )
                    AppStateRegistry.updateGestureMacroPlayback {
                        it.copy(
                            isPlaying = true,
                            currentRepeat = repeat,
                            totalRepeats = repeats,
                            currentStepIndex = idx + 1,
                            totalSteps = macro.steps.size,
                            elapsedMs = System.currentTimeMillis() - startMs,
                            stepStatuses = liveStepStatuses.toList(),
                            statusMessage = "Pass $repeat/$repeats • Step ${idx + 1}/${macro.steps.size}: ${step.displayLabel()}"
                        )
                    }

                    val stepStartMs = System.currentTimeMillis()
                    val stepOk = dispatchSingleStep(
                        a11y = RemoteControlAccessibilityService.instance,
                        step = step,
                        screenW = screenW,
                        screenH = screenH,
                        speed = speed
                    )
                    val stepActualMs = (System.currentTimeMillis() - stepStartMs).coerceAtLeast(1L)

                    if (!stepOk) {
                        liveStepStatuses[idx] = liveStepStatuses[idx].copy(
                            status = GestureStepExecutionStatus.FAILED,
                            actualDurationMs = stepActualMs,
                            errorMessage = "Gesture dispatch failed"
                        )
                        for (rem in (idx + 1) until liveStepStatuses.size) {
                            liveStepStatuses[rem] = liveStepStatuses[rem].copy(
                                status = GestureStepExecutionStatus.CANCELLED
                            )
                        }
                        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        val failMsg = "Macro '${macro.name}' failed at step ${idx + 1}/${macro.steps.size} (${step.displayLabel()})."
                        AppStateRegistry.updateGestureMacroPlayback {
                            GestureMacroPlaybackState(
                                isPlaying = false,
                                activeMacroId = macro.id,
                                activeMacroName = macro.name,
                                currentRepeat = repeat,
                                totalRepeats = repeats,
                                currentStepIndex = idx + 1,
                                totalSteps = macro.steps.size,
                                backendUsed = backend,
                                speedMultiplier = speed,
                                startedAtMs = startMs,
                                elapsedMs = elapsed,
                                stepStatuses = liveStepStatuses.toList(),
                                statusMessage = failMsg,
                                lastSuccess = false
                            )
                        }
                        persistRunRecord(
                            context,
                            GestureMacroRunRecord(
                                macroId = macro.id,
                                macroName = macro.name,
                                succeeded = false,
                                executedSteps = executedSteps,
                                totalSteps = totalPlannedSteps,
                                repeatsCompleted = repeatsCompleted,
                                totalRepeats = repeats,
                                backendUsed = backend,
                                durationMs = elapsed,
                                failedStepIndex = idx + 1,
                                message = failMsg
                            )
                        )
                        return GestureMacroPlaybackResult(
                            success = false,
                            macroId = macro.id,
                            macroName = macro.name,
                            executedSteps = executedSteps,
                            totalSteps = totalPlannedSteps,
                            repeatsCompleted = repeatsCompleted,
                            backendUsed = backend,
                            durationMs = elapsed,
                            message = failMsg
                        )
                    }

                    liveStepStatuses[idx] = liveStepStatuses[idx].copy(
                        status = GestureStepExecutionStatus.SUCCEEDED,
                        actualDurationMs = stepActualMs
                    )
                    executedSteps++
                    AppStateRegistry.updateGestureMacroPlayback {
                        it.copy(
                            elapsedMs = System.currentTimeMillis() - startMs,
                            stepStatuses = liveStepStatuses.toList()
                        )
                    }
                }
                if (!cancelRequested.get()) {
                    repeatsCompleted++
                }
            }

            val wasCancelled = cancelRequested.get()
            if (wasCancelled) {
                for (i in liveStepStatuses.indices) {
                    if (liveStepStatuses[i].status == GestureStepExecutionStatus.PENDING ||
                        liveStepStatuses[i].status == GestureStepExecutionStatus.WAITING_DELAY ||
                        liveStepStatuses[i].status == GestureStepExecutionStatus.EXECUTING
                    ) {
                        liveStepStatuses[i] = liveStepStatuses[i].copy(
                            status = GestureStepExecutionStatus.CANCELLED
                        )
                    }
                }
            }

            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val doneMsg = if (wasCancelled) {
                "Stopped '${macro.name}' after $executedSteps/$totalPlannedSteps step(s)."
            } else {
                "Completed '${macro.name}' ($executedSteps step${if (executedSteps == 1) "" else "s"} across $repeatsCompleted pass${if (repeatsCompleted == 1) "" else "es"} via $backend in ${elapsed}ms)."
            }
            AppStateRegistry.updateGestureMacroPlayback {
                GestureMacroPlaybackState(
                    isPlaying = false,
                    activeMacroId = macro.id,
                    activeMacroName = macro.name,
                    currentRepeat = repeatsCompleted,
                    totalRepeats = repeats,
                    currentStepIndex = macro.steps.size,
                    totalSteps = macro.steps.size,
                    backendUsed = backend,
                    speedMultiplier = speed,
                    startedAtMs = startMs,
                    elapsedMs = elapsed,
                    stepStatuses = liveStepStatuses.toList(),
                    statusMessage = doneMsg,
                    lastSuccess = !wasCancelled
                )
            }
            persistRunRecord(
                context,
                GestureMacroRunRecord(
                    macroId = macro.id,
                    macroName = macro.name,
                    succeeded = !wasCancelled,
                    executedSteps = executedSteps,
                    totalSteps = totalPlannedSteps,
                    repeatsCompleted = repeatsCompleted,
                    totalRepeats = repeats,
                    backendUsed = backend,
                    durationMs = elapsed,
                    failedStepIndex = null,
                    message = doneMsg
                )
            )
            return GestureMacroPlaybackResult(
                success = !wasCancelled,
                macroId = macro.id,
                macroName = macro.name,
                executedSteps = executedSteps,
                totalSteps = totalPlannedSteps,
                repeatsCompleted = repeatsCompleted,
                backendUsed = backend,
                durationMs = elapsed,
                message = doneMsg
            )
        } catch (e: CancellationException) {
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            for (i in liveStepStatuses.indices) {
                if (liveStepStatuses[i].status != GestureStepExecutionStatus.SUCCEEDED) {
                    liveStepStatuses[i] = liveStepStatuses[i].copy(
                        status = GestureStepExecutionStatus.CANCELLED
                    )
                }
            }
            AppStateRegistry.updateGestureMacroPlayback {
                GestureMacroPlaybackState(
                    isPlaying = false,
                    activeMacroId = macro.id,
                    activeMacroName = macro.name,
                    backendUsed = backend,
                    speedMultiplier = speed,
                    startedAtMs = startMs,
                    elapsedMs = elapsed,
                    stepStatuses = liveStepStatuses.toList(),
                    statusMessage = "Cancelled '${macro.name}'.",
                    lastSuccess = false
                )
            }
            throw e
        }
    }

    private suspend fun dispatchSingleStep(
        a11y: RemoteControlAccessibilityService?,
        step: GestureMacroStep,
        screenW: Int,
        screenH: Int,
        speed: Float
    ): Boolean {
        val sx = (step.startXNorm.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
        val sy = (step.startYNorm.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
        val ex = (step.endXNorm.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
        val ey = (step.endYNorm.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
        val scaledDur = (step.durationMs / speed).toLong().coerceIn(45L, 5_000L)

        if (a11y != null) {
            return when (step.type) {
                GestureMacroStepType.TAP -> a11y.performTap(sx, sy, scaledDur.coerceIn(45L, 350L))
                GestureMacroStepType.DOUBLE_TAP -> a11y.performDoubleTap(sx, sy)
                GestureMacroStepType.LONG_PRESS -> a11y.performTap(sx, sy, scaledDur.coerceIn(420L, 4_000L))
                GestureMacroStepType.SWIPE -> {
                    if (step.pointsNorm.size >= 3) {
                        val pts = step.pointsNorm.map { pt ->
                            GesturePoint(
                                x = (pt.x.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat()),
                                y = (pt.y.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                            )
                        }
                        a11y.performCustomGesture(
                            listOf(GestureStrokeSpec(points = pts, startTimeMs = 0L, durationMs = scaledDur.coerceIn(80L, 4_500L)))
                        )
                    } else {
                        a11y.performSwipe(sx, sy, ex, ey, scaledDur.coerceIn(80L, 4_500L))
                    }
                }
            }
        }

        if (!ShizukuAdbBridge.state.value.isReadyForAdb) return false
        return when (step.type) {
            GestureMacroStepType.TAP -> ShizukuAdbBridge.injectInputTap(sx.roundToInt(), sy.roundToInt()).success
            GestureMacroStepType.DOUBLE_TAP -> {
                val first = ShizukuAdbBridge.injectInputTap(sx.roundToInt(), sy.roundToInt()).success
                delay(90L)
                val second = ShizukuAdbBridge.injectInputTap(sx.roundToInt(), sy.roundToInt()).success
                first && second
            }
            GestureMacroStepType.LONG_PRESS -> ShizukuAdbBridge.injectInputSwipe(
                sx.roundToInt(), sy.roundToInt(), sx.roundToInt(), sy.roundToInt(),
                scaledDur.toInt().coerceIn(450, 4000)
            ).success
            GestureMacroStepType.SWIPE -> ShizukuAdbBridge.injectInputSwipe(
                sx.roundToInt(), sy.roundToInt(), ex.roundToInt(), ey.roundToInt(),
                scaledDur.toInt().coerceIn(80, 4500)
            ).success
        }
    }

    private fun formatSpeed(speed: Float): String {
        val rounded = (speed * 100f).roundToInt() / 100f
        return if (rounded % 1f == 0f) "${rounded.toInt()}x" else "${rounded}x"
    }
}
