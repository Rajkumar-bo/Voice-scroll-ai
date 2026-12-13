package com.example.ai

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.example.data.AiProvider
import com.example.data.AppStateRegistry
import com.example.data.AutonomousWorkflowRun
import com.example.data.TokenOptimizationLevel
import com.example.data.WorkflowRunStatus
import com.example.data.WorkflowStepTrace
import com.example.mcp.McpToolExecutor
import com.example.mcp.McpToolRegistry
import com.example.service.RemoteControlAccessibilityService
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val TAG = "AutonomousWorkflow"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

/**
 * Autonomous Firebase AI (Gemini) reasoning & execution engine embedded directly inside
 * the MCP server stack. Executes multi-step local Android device automation workflows
 * with structured JSON planning, multimodal screen analysis, dry-run planning, background
 * lifecycle tracking, and automatic gemini-4-hydrogen -> gemini-3.5-flash-lite failover.
 */
object AutonomousWorkflowEngine {

    val META_AI_TOOLS: Set<String> = setOf(
        "run_autonomous_workflow",
        "start_background_workflow",
        "get_workflow_status",
        "cancel_workflow",
        "gemini_analyze_screen"
    )

    enum class WorkflowBackend(val id: String, val label: String) {
        FIREBASE_GEMINI("firebase-gemini", "Firebase AI (Gemini)"),
        CLAUDE_API("claude-api", "Claude API"),
        OPENAI_API("openai-api", "OpenAI API"),
        UNAVAILABLE("unconfigured", "Not Configured")
    }

    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val runsById = ConcurrentHashMap<String, AutonomousWorkflowRun>()
    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    fun resolveBackend(context: Context): WorkflowBackend {
        val firebaseReady = FirebaseRuntimeConfig.ensureInitialized(context)
        val cfg = AppStateRegistry.config.value
        return when {
            cfg.activeAiProvider == AiProvider.CLAUDE_API && cfg.claudeApiKey.isNotBlank() -> WorkflowBackend.CLAUDE_API
            cfg.activeAiProvider == AiProvider.CHATGPT_API && cfg.openAiApiKey.isNotBlank() -> WorkflowBackend.OPENAI_API
            firebaseReady -> WorkflowBackend.FIREBASE_GEMINI
            cfg.claudeApiKey.isNotBlank() -> WorkflowBackend.CLAUDE_API
            cfg.openAiApiKey.isNotBlank() -> WorkflowBackend.OPENAI_API
            else -> WorkflowBackend.UNAVAILABLE
        }
    }

    private fun unconfiguredMessage(): String =
        "On-device Firebase AI is not initialized in this APK build (missing google-services.json) and no Claude/OpenAI API key is set. " +
            "Remote MCP clients can still call all 65 direct device, screen, file, Sandboxed VFS, and shell tools (scaffold_project, vfs_batch_write, write_file, read_screen, tap, run_shell) directly without run_autonomous_workflow. " +
            "To enable on-device autonomous workflows: install the APK generated directly from AI Studio, set GOOGLE_SERVICES_JSON_BASE64 in GitHub Secrets, paste google-services.json on the Control dashboard, or add a Claude/OpenAI key in Connect -> AI Keys."

    private val stepDecisionSchema = Schema.obj(
        properties = mapOf(
            "action" to Schema.enumeration(
                values = listOf("call_tool", "finish"),
                description = "Use 'call_tool' to invoke an Android MCP tool or 'finish' when the workflow goal is complete or cannot proceed."
            ),
            "thought" to Schema.string(
                description = "Concise 1-sentence reasoning for this step."
            ),
            "tool_name" to Schema.string(
                description = "Exact MCP tool name when action='call_tool'.",
                nullable = true
            ),
            "arguments_json" to Schema.string(
                description = "Valid JSON object string of arguments for tool_name.",
                nullable = true
            ),
            "final_summary" to Schema.string(
                description = "Clear summary of results when action='finish'.",
                nullable = true
            )
        ),
        optionalProperties = listOf("tool_name", "arguments_json", "final_summary")
    )

    private val dryRunPlanSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "High-level summary of the automation strategy"),
            "steps" to Schema.array(
                description = "Ordered MCP tool steps to accomplish the goal",
                items = Schema.obj(
                    properties = mapOf(
                        "thought" to Schema.string(description = "Why this step is needed"),
                        "tool_name" to Schema.string(description = "Exact MCP tool name"),
                        "arguments_json" to Schema.string(description = "JSON object string of arguments")
                    )
                )
            )
        )
    )

    private val screenAnalysisSchema = Schema.obj(
        properties = mapOf(
            "screen_summary" to Schema.string(description = "Concise summary of the current screen state"),
            "answer" to Schema.string(description = "Direct answer to the user/client question"),
            "recommended_actions" to Schema.array(
                description = "Concrete next MCP tool calls recommended for the screen",
                items = Schema.obj(
                    properties = mapOf(
                        "reason" to Schema.string(description = "Why this action helps"),
                        "tool_name" to Schema.string(description = "Recommended MCP tool name"),
                        "arguments_json" to Schema.string(description = "Suggested JSON arguments")
                    )
                )
            )
        )
    )

    private fun structuredConfig(schema: Schema, level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = schema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryStepModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = structuredConfig(stepDecisionSchema, ThinkingLevel.LOW)
        )
    }

    private val fallbackStepModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = structuredConfig(stepDecisionSchema, ThinkingLevel.MINIMAL)
        )
    }

    private val primaryPlanModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = structuredConfig(dryRunPlanSchema, ThinkingLevel.LOW)
        )
    }

    private val fallbackPlanModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = structuredConfig(dryRunPlanSchema, ThinkingLevel.MINIMAL)
        )
    }

    private val primaryVisionModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = structuredConfig(screenAnalysisSchema, ThinkingLevel.LOW)
        )
    }

    private val fallbackVisionModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = structuredConfig(screenAnalysisSchema, ThinkingLevel.MINIMAL)
        )
    }

    fun getWorkflow(runId: String): AutonomousWorkflowRun? = runsById[runId]

    fun listWorkflows(): List<AutonomousWorkflowRun> =
        runsById.values.sortedByDescending { it.startedAtMs }.take(20)

    fun cancelWorkflow(runId: String? = null): Int {
        val targetIds = if (runId.isNullOrBlank()) {
            activeJobs.keys.toList()
        } else {
            listOf(runId.trim())
        }
        var cancelled = 0
        for (id in targetIds) {
            val job = activeJobs.remove(id)
            if (job != null && job.isActive) {
                job.cancel()
                cancelled++
                runsById[id]?.let { existing ->
                    publishRun(
                        existing.copy(
                            status = WorkflowRunStatus.CANCELLED,
                            activeStepSummary = "Cancelled",
                            finalSummary = existing.finalSummary.ifBlank { "Workflow cancelled." },
                            completedAtMs = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
        return cancelled
    }

    fun startBackgroundWorkflow(
        context: Context,
        goal: String,
        source: String,
        maxSteps: Int = 8,
        dryRun: Boolean = false,
        scope: CoroutineScope = backgroundScope,
        onProgress: ((AutonomousWorkflowRun) -> Unit)? = null
    ): AutonomousWorkflowRun {
        val runId = "wf_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val safeMaxSteps = maxSteps.coerceIn(1, 12)
        val initial = AutonomousWorkflowRun(
            runId = runId,
            goal = goal.trim(),
            source = source,
            status = WorkflowRunStatus.QUEUED,
            dryRun = dryRun,
            maxSteps = safeMaxSteps,
            activeStepSummary = "Queued for Gemini autonomous execution..."
        )
        publishRun(initial)
        onProgress?.invoke(initial)

        val job = scope.launch {
            try {
                executeWorkflowInternal(
                    context = context,
                    existingRun = initial,
                    onProgress = onProgress
                )
            } finally {
                activeJobs.remove(runId)
            }
        }
        activeJobs[runId] = job
        return initial
    }

    suspend fun executeWorkflowSync(
        context: Context,
        goal: String,
        source: String,
        maxSteps: Int = 8,
        dryRun: Boolean = false,
        onProgress: ((AutonomousWorkflowRun) -> Unit)? = null
    ): AutonomousWorkflowRun {
        val runId = "wf_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val initial = AutonomousWorkflowRun(
            runId = runId,
            goal = goal.trim(),
            source = source,
            status = WorkflowRunStatus.RUNNING,
            dryRun = dryRun,
            maxSteps = maxSteps.coerceIn(1, 12),
            activeStepSummary = "Starting Gemini autonomous workflow..."
        )
        publishRun(initial)
        onProgress?.invoke(initial)
        return executeWorkflowInternal(context, initial, onProgress)
    }

    suspend fun analyzeScreenWithGemini(
        context: Context,
        question: String,
        includeScreenshot: Boolean = false
    ): Result<String> {
        val backend = resolveBackend(context)
        if (backend == WorkflowBackend.UNAVAILABLE) {
            return Result.failure(IllegalStateException(unconfiguredMessage()))
        }

        val svc = RemoteControlAccessibilityService.instance
        val config = AppStateRegistry.config.value
        val screenTree = svc?.readScreenTree(config.tokenOptimization, includeAllWindows = true)?.compactText
            ?: "Accessibility Service not connected; screen hierarchy unavailable."

        val screenshotBase64 = if (includeScreenshot && svc != null) {
            svc.captureScreenshotBase64(quality = 50).getOrNull()
        } else {
            null
        }
        val screenshotBitmap = if (backend == WorkflowBackend.FIREBASE_GEMINI && !screenshotBase64.isNullOrBlank()) {
            runCatching {
                val bytes = Base64.decode(screenshotBase64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
        } else {
            null
        }

        val promptText = buildString {
            appendLine("You are the on-device Android MCP Vision & UI Reasoning Agent.")
            appendLine("Analyze the live Android screen hierarchy" + if (screenshotBitmap != null) " and attached screenshot" else "" + ".")
            appendLine("Question / Goal: ${question.ifBlank { "Describe what is currently on screen and suggest the next useful automation actions." }}")
            appendLine("\nCompact Screen Tree:\n${screenTree.take(6000)}")
            appendLine("\nAvailable key MCP screen tools: tap, double_tap, long_press, swipe, scroll, scroll_to_text, type_text, press_key_action, perform_node_action, inspect_node, press_back, press_home, launch_app.")
            if (backend != WorkflowBackend.FIREBASE_GEMINI) {
                appendLine("\nRespond ONLY with raw JSON matching: {\"screen_summary\":\"...\",\"answer\":\"...\",\"recommended_actions\":[{\"reason\":\"...\",\"tool_name\":\"...\",\"arguments_json\":\"{}\"}]}")
            }
        }

        return try {
            val (jsonStr, usedModel) = when (backend) {
                WorkflowBackend.FIREBASE_GEMINI -> runWithFallback(primaryVisionModel, fallbackVisionModel) { model ->
                    val payload = content("user") {
                        if (screenshotBitmap != null) image(screenshotBitmap)
                        text(promptText)
                    }
                    val buf = StringBuilder()
                    model.generateContentStream(payload).collect { chunk ->
                        buf.append(chunk.text.orEmpty())
                    }
                    buf.toString()
                }
                WorkflowBackend.CLAUDE_API -> requestClaudeJson(promptText)
                WorkflowBackend.OPENAI_API -> requestOpenAiJson(promptText)
                WorkflowBackend.UNAVAILABLE -> throw IllegalStateException(unconfiguredMessage())
            }
            val cleanJson = extractJsonObjectString(jsonStr)
            if (cleanJson.isBlank()) {
                Result.failure(IllegalStateException("AI model returned an empty screen analysis."))
            } else {
                val parsed = JSONObject(cleanJson).apply {
                    put("model", usedModel)
                    put("backend", backend.id)
                    put("used_screenshot", screenshotBitmap != null)
                }
                Result.success(parsed.toString(2))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Screen analysis timed out", e)
            Result.failure(IllegalStateException("Screen analysis timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Screen analysis failed", e)
            Result.failure(e)
        } finally {
            screenshotBitmap?.recycle()
        }
    }

    private suspend fun executeWorkflowInternal(
        context: Context,
        existingRun: AutonomousWorkflowRun,
        onProgress: ((AutonomousWorkflowRun) -> Unit)?
    ): AutonomousWorkflowRun {
        val backend = resolveBackend(context)
        if (backend == WorkflowBackend.UNAVAILABLE) {
            val failed = existingRun.copy(
                status = WorkflowRunStatus.FAILED,
                activeStepSummary = "AI engine unconfigured",
                errorMessage = unconfiguredMessage(),
                completedAtMs = System.currentTimeMillis()
            )
            publishRun(failed)
            onProgress?.invoke(failed)
            return failed
        }

        var current = existingRun.copy(
            status = WorkflowRunStatus.RUNNING,
            activeStepSummary = if (existingRun.dryRun) "Drafting execution plan with ${backend.label}..." else "Inspecting context & planning step 1 (${backend.label})..."
        )
        publishRun(current)
        onProgress?.invoke(current)

        val executor = McpToolExecutor(context.applicationContext)
        val systemCatalog = buildAutonomousSystemPrompt(current.maxSteps, current.dryRun)

        try {
            if (current.dryRun) {
                val screenHint = RemoteControlAccessibilityService.instance
                    ?.readScreenTree(TokenOptimizationLevel.AGGRESSIVE)
                    ?.compactText
                    ?.take(2500)
                    .orEmpty()
                val prompt = buildString {
                    appendLine(systemCatalog)
                    if (screenHint.isNotBlank()) {
                        appendLine("\nCurrent Screen Snapshot:\n$screenHint")
                    }
                    appendLine("\nGoal to plan (DRY RUN - do NOT execute): ${current.goal}")
                    if (backend != WorkflowBackend.FIREBASE_GEMINI) {
                        appendLine("\nRespond ONLY with raw JSON matching: {\"summary\":\"...\",\"steps\":[{\"thought\":\"...\",\"tool_name\":\"...\",\"arguments_json\":\"{}\"}]}")
                    }
                }
                val (planJsonStr, usedModel) = requestStructuredJson(
                    backend = backend,
                    prompt = prompt,
                    primary = primaryPlanModel,
                    fallback = fallbackPlanModel
                )
                val parsed = JSONObject(extractJsonObjectString(planJsonStr))
                val summary = parsed.optString("summary", "Generated autonomous workflow plan.")
                val stepsArr = parsed.optJSONArray("steps") ?: JSONArray()
                val plannedSteps = buildList {
                    for (i in 0 until stepsArr.length()) {
                        val s = stepsArr.optJSONObject(i) ?: continue
                        add(
                            WorkflowStepTrace(
                                stepNumber = i + 1,
                                thought = s.optString("thought", ""),
                                toolName = s.optString("tool_name", ""),
                                argsJson = s.optString("arguments_json", "{}"),
                                outputPreview = "[Dry Run] Not executed",
                                success = true,
                                durationMs = 0L
                            )
                        )
                    }
                }
                val done = current.copy(
                    status = WorkflowRunStatus.COMPLETED,
                    currentStep = plannedSteps.size,
                    activeStepSummary = "Dry-run plan ready (${plannedSteps.size} steps)",
                    steps = plannedSteps,
                    finalSummary = summary,
                    modelUsed = usedModel,
                    completedAtMs = System.currentTimeMillis()
                )
                publishRun(done)
                onProgress?.invoke(done)
                return done
            }

            val observations = StringBuilder()
            val executedSteps = mutableListOf<WorkflowStepTrace>()
            var lastModel = PRIMARY_MODEL
            var finalSummary = ""

            for (step in 1..current.maxSteps) {
                currentCoroutineContext().ensureActive()
                current = current.copy(
                    currentStep = step,
                    activeStepSummary = "Step $step/${current.maxSteps}: ${backend.label} reasoning..."
                )
                publishRun(current)
                onProgress?.invoke(current)

                val stepPrompt = buildString {
                    appendLine(systemCatalog)
                    appendLine("\nAutonomous Workflow Goal: ${current.goal}")
                    if (observations.isNotEmpty()) {
                        appendLine("\nExecution History & Tool Observations:\n$observations")
                    }
                    appendLine("\nDecide step $step of ${current.maxSteps}. Call the next MCP tool or return action='finish' with final_summary.")
                    if (backend != WorkflowBackend.FIREBASE_GEMINI) {
                        appendLine("Respond ONLY with raw JSON matching: {\"action\":\"call_tool\"|\"finish\",\"thought\":\"...\",\"tool_name\":\"...\",\"arguments_json\":\"{}\",\"final_summary\":\"...\"}")
                    }
                }

                val (decisionJsonStr, usedModel) = requestStructuredJson(
                    backend = backend,
                    prompt = stepPrompt,
                    primary = primaryStepModel,
                    fallback = fallbackStepModel
                )
                lastModel = usedModel

                val cleanJson = extractJsonObjectString(decisionJsonStr)
                if (cleanJson.isBlank()) {
                    throw IllegalStateException("AI model returned an empty planning response at step $step.")
                }

                val decision = JSONObject(cleanJson)
                val action = decision.optString("action", "finish")
                val thought = decision.optString("thought", "").trim()
                val toolName = decision.optString("tool_name", "").trim()

                if (action != "call_tool" || toolName.isEmpty() || toolName == "null") {
                    finalSummary = decision.optString("final_summary", "").ifBlank {
                        thought.ifBlank { "Autonomous workflow completed in ${executedSteps.size} step(s)." }
                    }
                    break
                }

                if (toolName in META_AI_TOOLS) {
                    observations.appendLine("Step $step blocked: meta tool '$toolName' cannot be invoked recursively.")
                    continue
                }

                val argsJson = decision.optString("arguments_json", "{}").ifBlank { "{}" }
                val argsObj = runCatching { JSONObject(argsJson) }.getOrDefault(JSONObject())

                current = current.copy(
                    activeStepSummary = "Step $step/${current.maxSteps}: $toolName"
                )
                publishRun(current)
                onProgress?.invoke(current)

                val result = executor.execute(
                    toolName = toolName,
                    args = argsObj,
                    source = "Gemini MCP Agent (${current.source})"
                )

                val trace = WorkflowStepTrace(
                    stepNumber = step,
                    thought = thought,
                    toolName = toolName,
                    argsJson = argsObj.toString(),
                    outputPreview = result.text.take(450),
                    success = result.success,
                    durationMs = result.durationMs
                )
                executedSteps.add(trace)
                observations.appendLine(
                    "Step $step | thought=$thought | tool=$toolName args=$argsObj | success=${result.success} (${result.durationMs}ms):\n${result.text.take(2200)}\n"
                )

                current = current.copy(
                    steps = executedSteps.toList(),
                    modelUsed = lastModel,
                    activeStepSummary = "Step $step/${current.maxSteps}: $toolName ${if (result.success) "OK" else "ERR"}"
                )
                publishRun(current)
                onProgress?.invoke(current)
            }

            if (finalSummary.isBlank()) {
                val okCount = executedSteps.count { it.success }
                finalSummary = "Executed ${executedSteps.size} autonomous step(s) ($okCount succeeded) for goal: ${current.goal}"
            }

            val completed = current.copy(
                status = WorkflowRunStatus.COMPLETED,
                steps = executedSteps.toList(),
                activeStepSummary = "Completed (${executedSteps.size} steps)",
                finalSummary = finalSummary,
                modelUsed = lastModel,
                completedAtMs = System.currentTimeMillis()
            )
            publishRun(completed)
            onProgress?.invoke(completed)
            return completed
        } catch (e: CancellationException) {
            val cancelled = current.copy(
                status = WorkflowRunStatus.CANCELLED,
                activeStepSummary = "Cancelled",
                finalSummary = "Workflow cancelled at step ${current.currentStep}.",
                completedAtMs = System.currentTimeMillis()
            )
            publishRun(cancelled)
            onProgress?.invoke(cancelled)
            throw e
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Autonomous workflow timed out", e)
            val failed = current.copy(
                status = WorkflowRunStatus.FAILED,
                activeStepSummary = "Timed out",
                errorMessage = "Gemini reasoning timed out after fallback attempt. Please try again.",
                completedAtMs = System.currentTimeMillis()
            )
            publishRun(failed)
            onProgress?.invoke(failed)
            return failed
        } catch (e: Exception) {
            Log.e(TAG, "Autonomous workflow failed", e)
            val failed = current.copy(
                status = WorkflowRunStatus.FAILED,
                activeStepSummary = "Failed",
                errorMessage = e.localizedMessage ?: e.javaClass.simpleName,
                completedAtMs = System.currentTimeMillis()
            )
            publishRun(failed)
            onProgress?.invoke(failed)
            return failed
        }
    }

    fun formatRunAsJson(run: AutonomousWorkflowRun): JSONObject = JSONObject().apply {
        put("run_id", run.runId)
        put("goal", run.goal)
        put("source", run.source)
        put("status", run.status.name)
        put("dry_run", run.dryRun)
        put("current_step", run.currentStep)
        put("max_steps", run.maxSteps)
        put("active_step_summary", run.activeStepSummary)
        put("model", run.modelUsed)
        if (run.finalSummary.isNotBlank()) put("final_summary", run.finalSummary)
        if (!run.errorMessage.isNullOrBlank()) put("error", run.errorMessage)
        put("started_at_ms", run.startedAtMs)
        if (run.completedAtMs != null) put("completed_at_ms", run.completedAtMs)
        put("steps", JSONArray().apply {
            run.steps.forEach { s ->
                put(
                    JSONObject().apply {
                        put("step", s.stepNumber)
                        put("thought", s.thought)
                        if (!s.toolName.isNullOrBlank()) put("tool", s.toolName)
                        put("args", s.argsJson)
                        put("success", s.success)
                        put("duration_ms", s.durationMs)
                        put("output", s.outputPreview)
                    }
                )
            }
        })
    }

    private fun buildAutonomousSystemPrompt(maxSteps: Int, dryRun: Boolean): String {
        val config = AppStateRegistry.config.value
        val enabledTools = McpToolRegistry.allTools
            .filter { it.name !in META_AI_TOOLS }
            .filter { it.name !in config.disabledTools }
            .filter { !(config.readOnlyMode && it.isWriteAction) }

        val toolList = enabledTools.joinToString("\n") {
            "- ${it.name}: ${it.description} | schema=${it.inputSchemaJson}"
        }

        return """
            You are the autonomous on-device Gemini Agent running directly inside Android Remote MCP Service.
            Your job is to reason step-by-step and safely accomplish remote device automation workflows using real Android MCP tools.
            Accessibility Connected: ${AppStateRegistry.accessibilityConnected.value}
            Privacy Mode: ${if (config.privacy.enabled) "ON (PII redacted locally)" else "OFF"}
            Read-Only Lock: ${if (config.readOnlyMode) "ON (write/touch tools disabled)" else "OFF"}
            Mode: ${if (dryRun) "DRY RUN (plan only)" else "AUTONOMOUS EXECUTION (up to $maxSteps steps)"}
            
            Available Android MCP Tools (${enabledTools.size}):
            $toolList
            
            Guidelines:
            - Prefer direct Android intent/system tools (launch_app, open_system_settings, web_search, open_maps, set_alarm_or_timer, volume_control, media_control, toggle_flashlight, get_device_info, get_notifications) when applicable.
            - For web browser automation, use browser_open, browser_read_page, browser_navigate_bar, browser_action, and browser_interact.
            - For creating, editing, searching, or saving app projects and files on the phone, use scaffold_project, write_file, patch_file, read_file, list_files, create_directory, search_files, run_shell, and export_project_zip (which exports a .zip directly to Downloads/RemoteMCP).
            - For screen automation, inspect with read_screen or find_nodes first to get @nodeIds, then act with tap, perform_node_action, swipe, scroll_to_text, type_text, or simulate_gesture.
            - Verify transitions with wait_for_element or read_screen before finishing when state matters.
            - Stop immediately with action='finish' as soon as the goal is satisfied or blocked by a missing permission.
        """.trimIndent()
    }

    private suspend fun requestStructuredJson(
        backend: WorkflowBackend,
        prompt: String,
        primary: GenerativeModel,
        fallback: GenerativeModel
    ): Pair<String, String> {
        return when (backend) {
            WorkflowBackend.FIREBASE_GEMINI -> runWithFallback(primary, fallback) { model ->
                val buf = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buf.append(chunk.text.orEmpty())
                }
                buf.toString()
            }
            WorkflowBackend.CLAUDE_API -> requestClaudeJson(prompt)
            WorkflowBackend.OPENAI_API -> requestOpenAiJson(prompt)
            WorkflowBackend.UNAVAILABLE -> throw IllegalStateException(unconfiguredMessage())
        }
    }

    private suspend fun requestClaudeJson(prompt: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val cfg = AppStateRegistry.config.value
        val apiKey = cfg.claudeApiKey.trim()
        val modelName = cfg.claudeModel.ifBlank { "claude-sonnet-4-20250514" }
        val payload = JSONObject().apply {
            put("model", modelName)
            put("max_tokens", 2048)
            put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        }
        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .addHeader("content-type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val text = okHttp.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Claude API HTTP ${resp.code}: ${body.take(220)}")
            }
            val arr = JSONObject(body).optJSONArray("content") ?: JSONArray()
            buildString {
                for (i in 0 until arr.length()) {
                    val block = arr.optJSONObject(i)
                    if (block?.optString("type") == "text") {
                        append(block.optString("text"))
                    }
                }
            }
        }
        text to modelName
    }

    private suspend fun requestOpenAiJson(prompt: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val cfg = AppStateRegistry.config.value
        val apiKey = cfg.openAiApiKey.trim()
        val modelName = cfg.openAiModel.ifBlank { "gpt-4o-mini" }
        val payload = JSONObject().apply {
            put("model", modelName)
            put("response_format", JSONObject().put("type", "json_object"))
            put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        }
        val req = Request.Builder()
            .url("https://api.openai.com/v1/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val text = okHttp.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("OpenAI API HTTP ${resp.code}: ${body.take(220)}")
            }
            JSONObject(body)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .optString("content", "")
        }
        text to modelName
    }

    private fun extractJsonObjectString(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed
        val first = trimmed.indexOf('{')
        val last = trimmed.lastIndexOf('}')
        return if (first >= 0 && last > first) trimmed.substring(first, last + 1) else trimmed
    }

    private fun publishRun(run: AutonomousWorkflowRun) {
        runsById[run.runId] = run
        AppStateRegistry.upsertWorkflowRun(run)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): Pair<T, String> {
        try {
            val res = withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
            return res to PRIMARY_MODEL
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ($PRIMARY_MODEL) timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back to $FALLBACK_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model ($PRIMARY_MODEL) hit transient error; falling back to $FALLBACK_MODEL", e)
        }
        val fallbackRes = withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
        return fallbackRes to FALLBACK_MODEL
    }
}
