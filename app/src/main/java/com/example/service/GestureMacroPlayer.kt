package com.example.service

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.example.data.AppStateRegistry
import com.example.data.GestureMacro
import com.example.data.GestureMacroPlaybackResult
import com.example.data.GestureMacroPlaybackState
import com.example.data.GestureMacroRunRecord
import com.example.data.GestureMacroStep
import com.example.data.GestureMacroStepType
import com.example.data.GestureStepExecutionStatus
import com.example.data.GestureStepTelemetry
import com.example.data.MacroLatencyThresholdDefaults
import com.example.data.MacroRetryDefaults
import com.example.data.ServerConfig
import com.example.data.SettingsRepository
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogCategory
import com.example.data.TelemetryLogSeverity
import com.example.data.TunnelAutoTurboDefaults
import com.example.data.TunnelMode
import com.example.data.TunnelStatus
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
                delayBeforeMs = (step.delayBeforeMs / speed).toLong().coerceIn(0L, 30_000L),
                targetDurationMs = (step.effectiveDurationMs() / speed).toLong().coerceIn(45L, 15_000L),
                actualDurationMs = 0L,
                startXNorm = step.startXNorm,
                startYNorm = step.startYNorm,
                endXNorm = step.endXNorm,
                endYNorm = step.endYNorm,
                pointsNorm = step.pointsNorm,
                strokes = step.strokes
            )
        }
    }

    private suspend fun persistRunRecord(context: Context, record: GestureMacroRunRecord) {
        val updated = AppStateRegistry.recordGestureMacroRun(record)
        val cfg = AppStateRegistry.config.value
        if (cfg.macroLatencyWarningEnabled && updated.isNotEmpty()) {
            val (safeWarnMs, safeCritMs) = MacroLatencyThresholdDefaults.normalize(
                cfg.macroLatencyWarningMs,
                cfg.macroLatencyCriticalMs
            )
            val avgLatencyMs = (updated.sumOf { it.durationMs }.toDouble() / updated.size).toLong()
            if (avgLatencyMs >= safeWarnMs || record.durationMs >= safeWarnMs) {
                val isCritical = avgLatencyMs >= safeCritMs || record.durationMs >= safeCritMs
                if (cfg.macroLatencyAudioAlertEnabled || cfg.macroLatencyVibrationAlertEnabled) {
                    GestureFeedbackEngine.playLatencyThresholdAlert(
                        context = context,
                        isCritical = isCritical,
                        audioEnabled = cfg.macroLatencyAudioAlertEnabled,
                        vibrationEnabled = cfg.macroLatencyVibrationAlertEnabled
                    )
                }
                val activeLimit = if (isCritical) safeCritMs else safeWarnMs
                AppStateRegistry.recordTelemetryEvent(
                    TelemetryEventLog(
                        category = TelemetryLogCategory.WARNING_ALERT,
                        severity = if (isCritical) TelemetryLogSeverity.ERROR else TelemetryLogSeverity.WARNING,
                        title = if (isCritical) "Critical macro latency alert" else "Macro latency warning alert",
                        message = "'${record.macroName}' finished in ${record.durationMs}ms (avg ${avgLatencyMs}ms vs ${activeLimit}ms limit).",
                        source = "GestureMacroPlayer",
                        detail = "Macro ID: ${record.macroId} • Audio: ${if (cfg.macroLatencyAudioAlertEnabled) "ON" else "OFF"} • Vibe: ${if (cfg.macroLatencyVibrationAlertEnabled) "ON" else "OFF"}"
                    )
                )
            }
        }
        runCatching {
            withContext(Dispatchers.IO) {
                SettingsRepository(context.applicationContext).saveGestureMacroRunHistory(updated)
            }
        }
    }

    private data class LatencySpikeDetection(
        val isSpiking: Boolean,
        val reason: String
    )

    private data class AttemptExecutionOutcome(
        val result: GestureMacroPlaybackResult,
        val wasCancelled: Boolean,
        val failedStepIndex: Int?,
        val stepStatuses: List<GestureStepTelemetry>
    )

    private fun detectNetworkOrTunnelLatencySpike(
        context: Context,
        cfg: ServerConfig,
        attemptDurationMs: Long
    ): LatencySpikeDetection {
        val net = AppStateRegistry.networkLatency.value
        val stats = AppStateRegistry.runtimeStats.value
        val wsThresholdMs = TunnelAutoTurboDefaults.normalize(cfg.wsPingWarningThresholdMs)
        val jitterThresholdMs = (wsThresholdMs / 2L).coerceAtLeast(100L)
        val (safeMacroWarnMs, _) = MacroLatencyThresholdDefaults.normalize(
            cfg.macroLatencyWarningMs,
            cfg.macroLatencyCriticalMs
        )

        net.lastRttMs?.let { rtt ->
            if (rtt >= wsThresholdMs) {
                return LatencySpikeDetection(true, "WS RTT ${rtt}ms >= ${wsThresholdMs}ms")
            }
        }
        net.avgRttMs?.let { avg ->
            if (avg >= wsThresholdMs) {
                return LatencySpikeDetection(true, "Avg tunnel RTT ${avg}ms >= ${wsThresholdMs}ms")
            }
        }
        if ((net.jitterMs != null && net.jitterMs >= jitterThresholdMs) || net.packetLossPercent >= 20) {
            return LatencySpikeDetection(
                true,
                "Network jitter ${net.jitterMs ?: 0}ms / ${net.packetLossPercent}% loss"
            )
        }
        if (stats.isRunning && (net.wsStatusLabel == "RECONNECTING" || net.wsStatusLabel == "WS ERROR")) {
            return LatencySpikeDetection(true, "WebSocket ${net.wsStatusLabel.lowercase()}")
        }
        if (cfg.tunnelMode == TunnelMode.BUILT_IN_HTTPS && stats.isRunning &&
            (stats.tunnelStatus == TunnelStatus.CONNECTING ||
                stats.tunnelStatus == TunnelStatus.ERROR ||
                !stats.tunnelError.isNullOrBlank())
        ) {
            return LatencySpikeDetection(true, "HTTPS tunnel ${stats.tunnelStatus.name.lowercase()}")
        }

        if (stats.isRunning && cfg.tunnelMode != TunnelMode.LOCAL_LAN) {
            val cm = runCatching {
                context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            }.getOrNull()
            if (cm != null) {
                val activeNet = cm.activeNetwork
                val caps = activeNet?.let { cm.getNetworkCapabilities(it) }
                if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    return LatencySpikeDetection(true, "Network connectivity unvalidated")
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED)
                ) {
                    return LatencySpikeDetection(true, "Network transport congested")
                }
            }
        }

        if (cfg.macroLatencyWarningEnabled && attemptDurationMs >= safeMacroWarnMs) {
            return LatencySpikeDetection(true, "Execution latency ${attemptDurationMs}ms >= ${safeMacroWarnMs}ms")
        }

        return LatencySpikeDetection(false, "")
    }

    suspend fun play(
        context: Context,
        macro: GestureMacro,
        repeatOverride: Int? = null,
        speedOverride: Float? = null,
        launchTargetApp: Boolean = false
    ): GestureMacroPlaybackResult {
        val overallStartMs = System.currentTimeMillis()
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

        cancelRequested.set(false)
        val cfg = AppStateRegistry.config.value
        val configuredMaxRetries = if (cfg.autoRetryFailedMacrosOnLatencySpike) {
            MacroRetryDefaults.normalizeRetries(cfg.macroMaxLatencyRetries)
        } else {
            0
        }

        var retriesPerformed = 0
        var lastRetryReason = ""
        var activeOutcome = executeSingleAttempt(
            context = context,
            macro = macro,
            repeats = repeats,
            speed = speed,
            launchTargetApp = launchTargetApp,
            retryAttempt = 0,
            maxRetries = configuredMaxRetries,
            retryReason = null
        )

        while (!activeOutcome.result.success && !activeOutcome.wasCancelled && !cancelRequested.get()) {
            val latestCfg = AppStateRegistry.config.value
            val maxRetriesNow = if (latestCfg.autoRetryFailedMacrosOnLatencySpike) {
                MacroRetryDefaults.normalizeRetries(latestCfg.macroMaxLatencyRetries)
            } else {
                0
            }
            if (retriesPerformed >= maxRetriesNow) break

            val spike = detectNetworkOrTunnelLatencySpike(
                context = context,
                cfg = latestCfg,
                attemptDurationMs = activeOutcome.result.durationMs
            )
            if (!spike.isSpiking) break

            retriesPerformed++
            lastRetryReason = spike.reason
            val retryPolicy = latestCfg.toMacroRetryPolicy()
            val backoffMs = MacroRetryDefaults.computeDelayForAttempt(
                attemptNumber = retriesPerformed,
                policy = retryPolicy,
                applyJitter = true
            )

            AppStateRegistry.recordTelemetryEvent(
                TelemetryEventLog(
                    category = TelemetryLogCategory.MACRO_RETRY,
                    severity = TelemetryLogSeverity.WARNING,
                    title = "Macro retry $retriesPerformed/$maxRetriesNow scheduled",
                    message = "Retrying '${macro.name}' due to ${spike.reason} (backoff ${backoffMs}ms).",
                    source = "GestureMacroPlayer",
                    detail = "Strategy: ${retryPolicy.strategy.label} (${retryPolicy.initialBackoffMs}ms base, ±${retryPolicy.jitterPercent}% jitter) • Failed step: ${activeOutcome.failedStepIndex ?: "?"}/${macro.steps.size} • Attempt msg: ${activeOutcome.result.message}"
                )
            )

            AppStateRegistry.updateGestureMacroPlayback { current ->
                current.copy(
                    isPlaying = true,
                    retryAttempt = retriesPerformed,
                    maxRetries = maxRetriesNow,
                    retryReason = spike.reason,
                    elapsedMs = (System.currentTimeMillis() - overallStartMs).coerceAtLeast(1L),
                    statusMessage = "Latency spike (${spike.reason}) — retrying '${macro.name}' ($retriesPerformed/$maxRetriesNow) in ${backoffMs}ms...",
                    lastSuccess = null
                )
            }

            var remainingWait = backoffMs
            while (remainingWait > 0L && !cancelRequested.get()) {
                currentCoroutineContext().ensureActive()
                val slice = remainingWait.coerceAtMost(150L)
                delay(slice)
                remainingWait -= slice
            }
            if (cancelRequested.get()) {
                activeOutcome = activeOutcome.copy(wasCancelled = true)
                break
            }

            activeOutcome = executeSingleAttempt(
                context = context,
                macro = macro,
                repeats = repeats,
                speed = speed,
                launchTargetApp = launchTargetApp && retriesPerformed == 1,
                retryAttempt = retriesPerformed,
                maxRetries = maxRetriesNow,
                retryReason = spike.reason
            )
        }

        val totalElapsedMs = (System.currentTimeMillis() - overallStartMs).coerceAtLeast(1L)
        val finalBase = activeOutcome.result
        val finalMessage = when {
            activeOutcome.wasCancelled ->
                "Stopped '${macro.name}' after ${finalBase.executedSteps}/${finalBase.totalSteps} step(s)."
            finalBase.success && retriesPerformed > 0 ->
                "Recovered '${macro.name}' on retry $retriesPerformed/$configuredMaxRetries ($lastRetryReason) in ${totalElapsedMs}ms."
            !finalBase.success && retriesPerformed > 0 ->
                "Failed '${macro.name}' after $retriesPerformed/$configuredMaxRetries retries ($lastRetryReason): ${finalBase.message}"
            else -> finalBase.message
        }

        if (retriesPerformed > 0 && !activeOutcome.wasCancelled) {
            AppStateRegistry.recordTelemetryEvent(
                TelemetryEventLog(
                    category = TelemetryLogCategory.MACRO_RETRY,
                    severity = if (finalBase.success) TelemetryLogSeverity.INFO else TelemetryLogSeverity.ERROR,
                    title = if (finalBase.success) {
                        "Macro recovered on retry $retriesPerformed/$configuredMaxRetries"
                    } else {
                        "Macro retries exhausted ($retriesPerformed/$configuredMaxRetries)"
                    },
                    message = finalMessage,
                    source = "GestureMacroPlayer",
                    detail = "Backend: ${finalBase.backendUsed} • Total elapsed: ${totalElapsedMs}ms • Trigger: $lastRetryReason"
                )
            )
        }

        AppStateRegistry.updateGestureMacroPlayback {
            GestureMacroPlaybackState(
                isPlaying = false,
                activeMacroId = macro.id,
                activeMacroName = macro.name,
                currentRepeat = if (finalBase.success) finalBase.repeatsCompleted else it.currentRepeat,
                totalRepeats = repeats,
                currentStepIndex = if (finalBase.success) macro.steps.size else it.currentStepIndex,
                totalSteps = macro.steps.size,
                backendUsed = finalBase.backendUsed,
                speedMultiplier = speed,
                startedAtMs = overallStartMs,
                elapsedMs = totalElapsedMs,
                stepStatuses = activeOutcome.stepStatuses,
                statusMessage = finalMessage,
                lastSuccess = finalBase.success && !activeOutcome.wasCancelled,
                retryAttempt = retriesPerformed,
                maxRetries = if (retriesPerformed > 0) configuredMaxRetries else 0,
                retryReason = lastRetryReason.takeIf { s -> s.isNotBlank() }
            )
        }

        persistRunRecord(
            context,
            GestureMacroRunRecord(
                macroId = macro.id,
                macroName = macro.name,
                succeeded = finalBase.success && !activeOutcome.wasCancelled,
                executedSteps = finalBase.executedSteps,
                totalSteps = finalBase.totalSteps,
                repeatsCompleted = finalBase.repeatsCompleted,
                totalRepeats = repeats,
                backendUsed = finalBase.backendUsed,
                durationMs = totalElapsedMs,
                failedStepIndex = if (finalBase.success) null else activeOutcome.failedStepIndex,
                retryCount = retriesPerformed,
                retryReason = lastRetryReason,
                message = finalMessage
            )
        )

        return finalBase.copy(
            durationMs = totalElapsedMs,
            retryCount = retriesPerformed,
            retryReason = lastRetryReason,
            message = finalMessage
        )
    }

    private suspend fun executeSingleAttempt(
        context: Context,
        macro: GestureMacro,
        repeats: Int,
        speed: Float,
        launchTargetApp: Boolean,
        retryAttempt: Int,
        maxRetries: Int,
        retryReason: String?
    ): AttemptExecutionOutcome {
        val startMs = System.currentTimeMillis()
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
            return AttemptExecutionOutcome(
                result = GestureMacroPlaybackResult(
                    success = false,
                    macroId = macro.id,
                    macroName = macro.name,
                    executedSteps = 0,
                    totalSteps = macro.steps.size * repeats,
                    repeatsCompleted = 0,
                    backendUsed = "none",
                    durationMs = elapsed,
                    message = msg
                ),
                wasCancelled = false,
                failedStepIndex = 1,
                stepStatuses = failedSteps
            )
        }

        val backend = if (a11y != null) "accessibility" else "shizuku_adb"
        val (screenW, screenH) = a11y?.getDisplayDimensions() ?: run {
            val dm = context.resources.displayMetrics
            dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
        }

        var liveStepStatuses = initialSteps.toMutableList()
        val retryPrefix = if (retryAttempt > 0) "Retry $retryAttempt/$maxRetries • " else ""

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
                statusMessage = "${retryPrefix}Running '${macro.name}' (${macro.steps.size} steps × $repeats @ ${formatSpeed(speed)})...",
                lastSuccess = null,
                retryAttempt = retryAttempt,
                maxRetries = maxRetries,
                retryReason = retryReason
            )
        }

        var executedSteps = 0
        var repeatsCompleted = 0
        val totalPlannedSteps = macro.steps.size * repeats

        try {
            val pkg = macro.targetPackage.trim()
            val alreadyForeground = pkg.equals(context.packageName, ignoreCase = true) ||
                AppStateRegistry.accessibilityTelemetry.value.foregroundPackage.equals(pkg, ignoreCase = true)
            if (launchTargetApp && pkg.isNotBlank() && !alreadyForeground) {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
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
                                statusMessage = "${retryPrefix}Pass $repeat/$repeats • Waiting ${scaledDelay}ms before Step ${idx + 1}/${macro.steps.size}"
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
                            statusMessage = "${retryPrefix}Pass $repeat/$repeats • Step ${idx + 1}/${macro.steps.size}: ${step.displayLabel()}"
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
                        return AttemptExecutionOutcome(
                            result = GestureMacroPlaybackResult(
                                success = false,
                                macroId = macro.id,
                                macroName = macro.name,
                                executedSteps = executedSteps,
                                totalSteps = totalPlannedSteps,
                                repeatsCompleted = repeatsCompleted,
                                backendUsed = backend,
                                durationMs = elapsed,
                                message = failMsg
                            ),
                            wasCancelled = false,
                            failedStepIndex = idx + 1,
                            stepStatuses = liveStepStatuses.toList()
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
            return AttemptExecutionOutcome(
                result = GestureMacroPlaybackResult(
                    success = !wasCancelled,
                    macroId = macro.id,
                    macroName = macro.name,
                    executedSteps = executedSteps,
                    totalSteps = totalPlannedSteps,
                    repeatsCompleted = repeatsCompleted,
                    backendUsed = backend,
                    durationMs = elapsed,
                    message = doneMsg
                ),
                wasCancelled = wasCancelled,
                failedStepIndex = null,
                stepStatuses = liveStepStatuses.toList()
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
                    lastSuccess = false,
                    retryAttempt = retryAttempt,
                    maxRetries = maxRetries,
                    retryReason = retryReason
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
        val scaledDur = (step.effectiveDurationMs() / speed).toLong().coerceIn(45L, 15_000L)

        if (a11y != null) {
            return when (step.type) {
                GestureMacroStepType.TAP -> a11y.performTap(sx, sy, scaledDur.coerceIn(45L, 350L))
                GestureMacroStepType.DOUBLE_TAP -> a11y.performDoubleTap(sx, sy)
                GestureMacroStepType.LONG_PRESS -> a11y.performTap(sx, sy, scaledDur.coerceIn(420L, 10_000L))
                GestureMacroStepType.SWIPE -> {
                    if (step.pointsNorm.size >= 3) {
                        val pts = step.pointsNorm.map { pt ->
                            GesturePoint(
                                x = (pt.x.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat()),
                                y = (pt.y.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                            )
                        }
                        a11y.performCustomGesture(
                            listOf(GestureStrokeSpec(points = pts, startTimeMs = 0L, durationMs = scaledDur.coerceIn(80L, 10_000L)))
                        )
                    } else {
                        a11y.performSwipe(sx, sy, ex, ey, scaledDur.coerceIn(80L, 10_000L))
                    }
                }
                GestureMacroStepType.MULTI_TOUCH -> {
                    val specs = step.resolvedStrokes().map { stroke ->
                        GestureStrokeSpec(
                            points = stroke.points.map { pt ->
                                GesturePoint(
                                    x = (pt.x.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat()),
                                    y = (pt.y.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                                )
                            },
                            startTimeMs = (stroke.startTimeOffsetMs / speed).toLong().coerceIn(0L, 15_000L),
                            durationMs = (stroke.durationMs / speed).toLong().coerceIn(45L, 10_000L)
                        )
                    }
                    a11y.performCustomGesture(specs)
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
                scaledDur.toInt().coerceIn(450, 10_000)
            ).success
            GestureMacroStepType.SWIPE -> ShizukuAdbBridge.injectInputSwipe(
                sx.roundToInt(), sy.roundToInt(), ex.roundToInt(), ey.roundToInt(),
                scaledDur.toInt().coerceIn(80, 10_000)
            ).success
            GestureMacroStepType.MULTI_TOUCH -> {
                val sorted = step.resolvedStrokes().sortedBy { it.startTimeOffsetMs }
                var allOk = true
                var lastStartMs = 0L
                for (stroke in sorted) {
                    if (cancelRequested.get()) return false
                    val startMs = (stroke.startTimeOffsetMs / speed).toLong().coerceIn(0L, 15_000L)
                    val waitGap = (startMs - lastStartMs).coerceAtLeast(0L)
                    if (waitGap > 0L) delay(waitGap)
                    lastStartMs = startMs
                    val first = stroke.points.first()
                    val last = stroke.points.last()
                    val fx = (first.x.coerceIn(0f, 1f) * screenW).roundToInt().coerceIn(1, screenW - 1)
                    val fy = (first.y.coerceIn(0f, 1f) * screenH).roundToInt().coerceIn(1, screenH - 1)
                    val lx = (last.x.coerceIn(0f, 1f) * screenW).roundToInt().coerceIn(1, screenW - 1)
                    val ly = (last.y.coerceIn(0f, 1f) * screenH).roundToInt().coerceIn(1, screenH - 1)
                    val durMs = (stroke.durationMs / speed).toInt().coerceIn(45, 10_000)
                    val ok = if (stroke.points.size <= 1 && durMs <= 220) {
                        ShizukuAdbBridge.injectInputTap(fx, fy).success
                    } else {
                        ShizukuAdbBridge.injectInputSwipe(fx, fy, lx, ly, durMs).success
                    }
                    allOk = allOk && ok
                }
                allOk
            }
        }
    }

    private fun formatSpeed(speed: Float): String {
        val rounded = (speed * 100f).roundToInt() / 100f
        return if (rounded % 1f == 0f) "${rounded.toInt()}x" else "${rounded}x"
    }
}
