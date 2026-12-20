package com.example.playbook

import android.content.Context
import android.util.Log
import com.example.data.AppStateRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "PlaybookExecutionEngine"

object PlaybookExecutionEngine {

    private val engineScope = CoroutineScope(Dispatchers.Default + Job())
    private var runnerJob: Job? = null

    private val _activePlaybook = MutableStateFlow<Playbook?>(SamplePlaybooks.MORNING_COMMUTE_BRIEFING)
    val activePlaybook: StateFlow<Playbook?> = _activePlaybook.asStateFlow()

    private val _executionSpeed = MutableStateFlow(1.0f)
    val executionSpeed: StateFlow<Float> = _executionSpeed.asStateFlow()

    fun setSpeed(speed: Float) {
        _executionSpeed.value = speed.coerceIn(0.25f, 3.0f)
    }

    fun selectPlaybook(playbook: Playbook) {
        stopExecution()
        _activePlaybook.value = playbook.copy(
            isRunning = false,
            currentStepIndex = -1,
            nodes = playbook.nodes.map { it.copy(status = PlaybookNodeStatus.IDLE, executionLog = null) },
            logs = emptyList()
        )
    }

    fun startExecution(context: Context, onStepCompleted: ((PlaybookNode) -> Unit)? = null) {
        val current = _activePlaybook.value ?: return
        if (current.isRunning) return

        runnerJob?.cancel()
        runnerJob = engineScope.launch {
            AppStateRegistry.setHudThought("Executing Playbook: ${current.name}")

            _activePlaybook.update { pb ->
                pb?.copy(
                    isRunning = true,
                    currentStepIndex = 0,
                    nodes = pb.nodes.map { it.copy(status = PlaybookNodeStatus.PENDING) },
                    logs = listOf(
                        PlaybookRunLog(
                            nodeId = "start",
                            nodeTitle = "Playbook Start",
                            message = "Starting autonomous execution: ${pb.name}"
                        )
                    )
                )
            }

            val nodes = current.nodes
            for ((index, node) in nodes.withIndex()) {
                if (!isActive) break

                // Wait while user paused automation via floating HUD
                while (AppStateRegistry.isAutomationPaused.value && isActive) {
                    delay(300L)
                }

                _activePlaybook.update { pb ->
                    pb?.copy(
                        currentStepIndex = index,
                        nodes = pb.nodes.mapIndexed { i, n ->
                            if (i == index) n.copy(status = PlaybookNodeStatus.RUNNING) else n
                        },
                        logs = pb.logs + PlaybookRunLog(
                            nodeId = node.id,
                            nodeTitle = node.title,
                            message = "Step ${index + 1}/${nodes.size}: Executing ${node.type.displayName} (${node.description})"
                        )
                    )
                }

                AppStateRegistry.setHudThought("Step ${index + 1}: ${node.title}")

                // Simulated step action execution
                val speed = _executionSpeed.value
                val stepDuration = (node.delayAfterMs / speed).toLong().coerceAtLeast(300L)
                delay(stepDuration)

                val success = true
                val logDetail = "Step ${node.title} executed successfully. Duration: ${stepDuration}ms."

                _activePlaybook.update { pb ->
                    pb?.copy(
                        nodes = pb.nodes.mapIndexed { i, n ->
                            if (i == index) {
                                n.copy(
                                    status = if (success) PlaybookNodeStatus.SUCCESS else PlaybookNodeStatus.FAILED,
                                    executionLog = logDetail
                                )
                            } else n
                        },
                        logs = pb.logs + PlaybookRunLog(
                            nodeId = node.id,
                            nodeTitle = node.title,
                            message = logDetail,
                            isError = !success
                        )
                    )
                }

                // Play acoustic sound pack feedback for successful node completion
                if (success) {
                    val currentConfig = AppStateRegistry.config.value
                    FlowchartAudioEngine.playNodeSuccessAudio(
                        context = context,
                        node = node,
                        stepIndex = index,
                        totalSteps = nodes.size,
                        config = currentConfig.toFlowchartAudioConfig()
                    )
                }

                onStepCompleted?.invoke(node)
            }

            _activePlaybook.update { pb ->
                pb?.copy(
                    isRunning = false,
                    currentStepIndex = -1,
                    logs = pb.logs + PlaybookRunLog(
                        nodeId = "end",
                        nodeTitle = "Completed",
                        message = "Playbook execution finished successfully."
                    )
                )
            }

            AppStateRegistry.setHudThought("Playbook Complete: ${current.name}")
        }
    }

    fun stopExecution() {
        runnerJob?.cancel()
        runnerJob = null
        _activePlaybook.update { pb ->
            pb?.copy(isRunning = false)
        }
        AppStateRegistry.setHudThought("Playbook stopped.")
    }

    fun resetPlaybook() {
        val current = _activePlaybook.value ?: return
        selectPlaybook(current)
    }
}
