package com.example.ai

import android.util.Log
import com.example.data.AiProvider
import com.example.data.AppStateRegistry
import com.example.data.ToolCallTrace
import com.example.mcp.McpToolExecutor
import com.example.mcp.McpToolRegistry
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "AiAgentOrchestrator"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_AGENT_STEPS = 8

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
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

data class AgentStepCallbacks(
    val onToolTrace: (ToolCallTrace) -> Unit,
    val onStreamDelta: (String) -> Unit
)

data class AgentTurnResult(
    val finalText: String,
    val toolTraces: List<ToolCallTrace>
)

/**
 * Multi-provider agentic MCP controller:
 * - Primary zero-config engine: Gemini via Firebase AI Logic (gemini-4-hydrogen + gemini-3.5-flash-lite failover)
 * - Optional BYOK engines: Anthropic Claude Messages API and OpenAI Chat Completions API via OkHttp
 */
class AiAgentOrchestrator(
    private val toolExecutor: McpToolExecutor
) {
    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val plannerSchema = Schema.obj(
        properties = mapOf(
            "action" to Schema.enumeration(
                values = listOf("call_tool", "respond"),
                description = "Choose 'call_tool' to invoke an Android MCP tool, or 'respond' if you already have enough information to answer the user."
            ),
            "tool_name" to Schema.string(
                description = "Exact MCP tool name when action is 'call_tool'",
                nullable = true
            ),
            "arguments_json" to Schema.string(
                description = "Valid JSON object string of tool arguments when action is 'call_tool', e.g. '{\"app\":\"Settings\"}'",
                nullable = true
            ),
            "thought" to Schema.string(
                description = "Brief 1-sentence reasoning for this step",
                nullable = true
            )
        ),
        optionalProperties = listOf("tool_name", "arguments_json", "thought")
    )

    private val intentSchema = Schema.obj(
        properties = mapOf(
            "category" to Schema.enumeration(
                values = AgentIntentCategory.entries.map { it.name },
                description = "Best matching high-level Android automation intent category"
            ),
            "action_label" to Schema.string(
                description = "Short 2-5 word UI badge summarizing the parsed intent, e.g. 'Tap Submit Button' or 'Check Battery & Notifications'"
            ),
            "suggested_tool" to Schema.string(
                description = "Best matching MCP tool name from the available tools list, or null for multi-step/conversational requests",
                nullable = true
            ),
            "arguments_json" to Schema.string(
                description = "JSON object string of extracted key-value slots/arguments from speech, e.g. '{\"app\":\"Settings\"}'",
                nullable = true
            ),
            "confidence" to Schema.double(
                description = "Confidence score between 0.0 and 1.0"
            ),
            "suggested_prompt" to Schema.string(
                description = "Clean, unambiguous imperative command ready for execution by the MCP AI Agent"
            ),
            "rationale" to Schema.string(
                description = "Brief 1-sentence explanation of why this intent and tool were selected",
                nullable = true
            )
        ),
        optionalProperties = listOf("suggested_tool", "arguments_json", "rationale")
    )

    private fun buildSystemPrompt(): String {
        val config = AppStateRegistry.config.value
        val enabledTools = McpToolRegistry.allTools
            .filter { it.name !in config.disabledTools }
            .filter { !(config.readOnlyMode && it.isWriteAction) }

        val groupedCatalog = enabledTools
            .groupBy { it.category }
            .entries
            .joinToString("\n\n") { (category, tools) ->
                val listText = tools.joinToString("\n") {
                    "- ${it.name}: ${it.description} | schema=${it.inputSchemaJson}"
                }
                "[${category.label}]\n$listText"
            }

        val savedGestureMacros = AppStateRegistry.gestureMacros.value
        val gestureMacroCatalog = if (savedGestureMacros.isEmpty()) {
            "(none recorded yet — user can record multi-tap touch macros in Gesture Macro Studio or ask you to save one with save_gesture_macro)"
        } else {
            savedGestureMacros.take(20).joinToString("\n") { m ->
                val pkgNote = if (m.targetPackage.isNotBlank()) " [app: ${m.targetPackage}]" else ""
                val descNote = if (m.description.isNotBlank()) " — ${m.description}" else ""
                "- \"${m.name}\" (id=${m.id}): ${m.compactSummary()}$pkgNote$descNote"
            }
        }

        return """
            You are the built-in Android Remote Control MCP Agent running directly on the user's phone.
            You can inspect and control virtually anything on the Android device using the ${enabledTools.size} enabled MCP tools below.
            Privacy Mode is ${if (config.privacy.enabled) "ON (PII is redacted into placeholders like [EMAIL_1])" else "OFF"}.
            Read-Only Mode is ${if (config.readOnlyMode) "ON (write/gesture tools are blocked)" else "OFF"}.
            
            Saved Touch Gesture Macros (replayable via play_gesture_macro):
            $gestureMacroCatalog
            
            Enabled MCP Tools:
            $groupedCatalog
            
            Rules:
            - Call tools only when needed to answer the user's request or perform the requested device action.
            - To search the phone, installed APKs, APK internal files/permissions/assets, mounted phone folders (Downloads/Documents), notifications, clipboard, or live screen text, use search_phone, search, fetch, search_apks, inspect_apk, list_phone_folders, search_phone_storage, and read_phone_file.
            - For creating, editing, searching, or saving app projects on the phone, use scaffold_project, write_file, patch_file, read_file, list_files, create_directory, search_files, run_shell, and export_project_zip (saves a .zip directly into Downloads/RemoteMCP).
            - For web browser tasks (Chrome, Firefox, Edge, Brave, Samsung Internet, WebView), prefer browser_list_browsers, browser_open, browser_read_page, browser_navigate_bar, browser_action (tabs, back, forward, refresh, find_in_page, desktop_site, scroll), and browser_interact (click, scroll_to_and_click, fill, submit).
            - For UI automation, prefer high-level intent tools (launch_app, open_system_settings, web_search, open_maps, dial_number, compose_sms, compose_email, set_alarm_or_timer, media_control, volume_control, toggle_flashlight, speak_text) when they directly accomplish the task.
            - ⚡ RECORDED MULTI-TAP GESTURE MACROS: Whenever the user asks to run, replay, repeat, or chain a saved touch gesture macro by name (or asks what gesture macros exist), use play_gesture_macro or list_gesture_macros directly! You can also create new multi-tap sequences with save_gesture_macro.
            - ⚡ LIVE SCREEN INTERACTION (ZERO-CREDIT DIRECT UI AUTOMATION): Always prefer live screen interaction tools (live_screen_interact, click_live_node, get_live_screen_state, read_screen, tap, type_text, scroll, press_back). DO NOT capture screenshots for regular UI navigation or screen inspection — live screen interaction operates directly on the live Android UI hierarchy with 0 vision token credits, exact @nodeId coordinates, and sub-50ms execution. Only take a screenshot if the user explicitly asks for an image/photo of the screen.
            - Visual gesture indicators (animated tap ripples, slide trails, scroll chevrons, and back action badges) are automatically rendered live directly on the user's phone display whenever you interact.
            - You have up to $MAX_AGENT_STEPS chained tool steps per turn for multi-step workflows.
            - Keep answers clear, concise, and grounded strictly in real tool outputs. Never fabricate device data.
        """.trimIndent()
    }

    private fun plannerGenerationConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = plannerSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun streamGenerationConfig(level: ThinkingLevel) = generationConfig {
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun intentGenerationConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = intentSchema
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryPlannerModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = plannerGenerationConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackPlannerModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = plannerGenerationConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryIntentModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = intentGenerationConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackIntentModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = intentGenerationConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryChatModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = streamGenerationConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackChatModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = streamGenerationConfig(ThinkingLevel.MINIMAL)
        )
    }

    /**
     * Parses a spoken user utterance into a structured [ParsedSpeechIntent] using built-in Gemini
     * (`Firebase.ai`) with automatic failover to `gemini-3.5-flash-lite`. Preserves the fast local
     * preview if offline or if Gemini cannot complete within the split timeout window.
     */
    suspend fun parseSpeechIntent(
        transcript: String,
        fastPreview: ParsedSpeechIntent?,
        savedMacroNames: List<String>
    ): SpeechIntentRefinementResult {
        val cleanTranscript = transcript.trim()
        val baseline = fastPreview ?: AgentSpeechIntentParser.parseStreamingIntent(
            rawTranscript = cleanTranscript,
            isFinal = true,
            savedMacroNames = savedMacroNames
        ) ?: ParsedSpeechIntent(
            rawTranscript = cleanTranscript,
            normalizedCommand = cleanTranscript,
            category = AgentIntentCategory.CONVERSATIONAL,
            actionLabel = "Gemini MCP Command",
            suggestedToolName = null,
            confidence = 0.6f,
            isFinal = true,
            suggestedPrompt = cleanTranscript
        )

        if (cleanTranscript.isEmpty()) {
            return SpeechIntentRefinementResult(intent = baseline)
        }

        val config = AppStateRegistry.config.value
        val enabledToolNames = McpToolRegistry.allTools
            .filter { it.name !in config.disabledTools }
            .filter { !(config.readOnlyMode && it.isWriteAction) }
            .joinToString(", ") { it.name }

        val macrosNote = if (savedMacroNames.isEmpty()) {
            "none"
        } else {
            savedMacroNames.take(15).joinToString(", ")
        }

        val prompt = """
            Parse this spoken Android voice command into a precise structured MCP automation intent.
            Spoken transcript: "$cleanTranscript"
            Read-Only Mode: ${config.readOnlyMode}
            Saved Gesture Macros: $macrosNote
            Available MCP Tools: $enabledToolNames
            Initial heuristic parse: action="${baseline.actionLabel}", tool=${baseline.suggestedToolName ?: "none"}, confidence=${baseline.confidence}

            Rules:
            - Correct obvious speech-to-text typos (e.g. app names or UI labels) in suggested_prompt and action_label.
            - Set suggested_tool only if a single primary tool clearly matches; leave null for multi-step workflows or open Q&A.
            - Keep action_label concise (2-5 words) and suggested_prompt clean, actionable, and faithful to user intent.
        """.trimIndent()

        return try {
            val jsonStr = runWithFallback(primaryIntentModel, fallbackIntentModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buf.append(chunk.text.orEmpty())
                }
                buf.toString()
            }
            val parsed = AgentSpeechIntentParser.parseGeminiIntentJson(
                jsonString = jsonStr,
                rawTranscript = cleanTranscript,
                fallbackPreview = baseline
            )
            if (parsed != null) {
                SpeechIntentRefinementResult(intent = parsed)
            } else {
                SpeechIntentRefinementResult(
                    intent = baseline,
                    geminiError = "Gemini returned an unreadable intent payload; using instant local parse."
                )
            }
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "Gemini speech-to-intent timed out; keeping fast preview", e)
            SpeechIntentRefinementResult(
                intent = baseline,
                geminiError = "Gemini intent refinement timed out; kept instant local parse."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini speech-to-intent failed", e)
            SpeechIntentRefinementResult(
                intent = baseline,
                geminiError = e.localizedMessage?.let { "Gemini parser fallback: $it" }
            )
        }
    }

    suspend fun runAgentTurn(
        userPrompt: String,
        conversationSummary: String,
        callbacks: AgentStepCallbacks
    ): AgentTurnResult {
        val config = AppStateRegistry.config.value
        return when (config.activeAiProvider) {
            AiProvider.GEMINI_BUILT_IN -> runGeminiAgentTurn(userPrompt, conversationSummary, callbacks)
            AiProvider.CLAUDE_API -> runClaudeAgentTurn(userPrompt, conversationSummary, callbacks)
            AiProvider.CHATGPT_API -> runOpenAiAgentTurn(userPrompt, conversationSummary, callbacks)
        }
    }

    private suspend fun runGeminiAgentTurn(
        userPrompt: String,
        conversationSummary: String,
        callbacks: AgentStepCallbacks
    ): AgentTurnResult {
        val traces = mutableListOf<ToolCallTrace>()
        val observations = StringBuilder()
        val sysPrompt = buildSystemPrompt()

        for (step in 1..MAX_AGENT_STEPS) {
            val plannerPrompt = buildString {
                appendLine(sysPrompt)
                if (conversationSummary.isNotBlank()) {
                    appendLine("\nRecent Conversation:\n$conversationSummary")
                }
                appendLine("\nUser Request: $userPrompt")
                if (observations.isNotEmpty()) {
                    appendLine("\nTool Observations So Far:\n$observations")
                }
                appendLine("\nDecide next step ($step/$MAX_AGENT_STEPS). If you need a tool, return action='call_tool' with tool_name and valid arguments_json. Otherwise return action='respond'.")
            }

            val planJsonStr = runWithFallback(primaryPlannerModel, fallbackPlannerModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(plannerPrompt).collect { chunk ->
                    buf.append(chunk.text.orEmpty())
                }
                buf.toString()
            }

            if (planJsonStr.isBlank()) break
            val planObj = runCatching { JSONObject(planJsonStr) }.getOrNull() ?: break
            val action = planObj.optString("action", "respond")
            val toolName = planObj.optString("tool_name", "").trim()

            if (action != "call_tool" || toolName.isEmpty() || toolName == "null") {
                break
            }

            val rawArgs = planObj.optString("arguments_json", "{}").ifBlank { "{}" }
            val argsObj = runCatching { JSONObject(rawArgs) }.getOrDefault(JSONObject())
            val exec = toolExecutor.execute(toolName, argsObj, "Gemini Agent")
            val trace = ToolCallTrace(
                toolName = toolName,
                argsJson = argsObj.toString(),
                resultText = exec.text,
                success = exec.success,
                piiRedactions = exec.piiRedactions,
                durationMs = exec.durationMs
            )
            traces.add(trace)
            callbacks.onToolTrace(trace)
            observations.appendLine("Step $step tool=$toolName args=${argsObj} success=${exec.success}:\n${exec.text.take(2500)}\n")
        }

        // Stream the final answer to the user
        val finalPrompt = buildString {
            appendLine(sysPrompt)
            if (conversationSummary.isNotBlank()) {
                appendLine("\nRecent Conversation:\n$conversationSummary")
            }
            appendLine("\nUser Request: $userPrompt")
            if (observations.isNotEmpty()) {
                appendLine("\nReal MCP Tool Results:\n$observations")
            }
            appendLine("\nProvide a helpful, concise answer summarizing what was inspected or performed.")
        }

        val finalText = runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(content("user") { text(finalPrompt) }).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    callbacks.onStreamDelta(accumulated.toString())
                }
            }
            accumulated.toString()
        }

        if (finalText.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }
        return AgentTurnResult(finalText, traces)
    }

    private suspend fun runClaudeAgentTurn(
        userPrompt: String,
        conversationSummary: String,
        callbacks: AgentStepCallbacks
    ): AgentTurnResult {
        val config = AppStateRegistry.config.value
        val apiKey = config.claudeApiKey.trim()
        if (apiKey.isEmpty()) {
            // No Anthropic API key configured: seamlessly run MCP tools via the built-in zero-key engine
            // so users are never blocked by an API key prompt.
            return try {
                runGeminiAgentTurn(userPrompt, conversationSummary, callbacks)
            } catch (e: Exception) {
                val stats = AppStateRegistry.runtimeStats.value
                val mcpUrl = config.mcpEndpoint(stats.localIp, stats.liveTunnelUrl)
                throw IllegalStateException(
                    "Built-in no-key AI engine is unavailable in this build (${e.localizedMessage ?: "not initialized"}). " +
                        "You can still connect Claude.ai or Claude Desktop directly to your keyless MCP server at $mcpUrl without any API key (Connect -> Claude Remote Connector)."
                )
            }
        }
        return runClaudeDirectApiTurn(userPrompt, conversationSummary, callbacks, apiKey)
    }

    private suspend fun runClaudeDirectApiTurn(
        userPrompt: String,
        conversationSummary: String,
        callbacks: AgentStepCallbacks,
        apiKey: String
    ): AgentTurnResult = withContext(Dispatchers.IO) {
        val config = AppStateRegistry.config.value

        val traces = mutableListOf<ToolCallTrace>()
        val toolsArray = JSONArray().apply {
            McpToolRegistry.allTools
                .filter { it.name !in config.disabledTools }
                .filter { !(config.readOnlyMode && it.isWriteAction) }
                .forEach { tool ->
                    put(
                        JSONObject().apply {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("input_schema", JSONObject(tool.inputSchemaJson))
                        }
                    )
                }
        }

        val messages = JSONArray().apply {
            val contentText = if (conversationSummary.isNotBlank()) {
                "Recent context:\n$conversationSummary\n\nUser request: $userPrompt"
            } else {
                userPrompt
            }
            put(JSONObject().put("role", "user").put("content", contentText))
        }

        var finalReply = ""
        for (step in 1..MAX_AGENT_STEPS) {
            val payload = JSONObject().apply {
                put("model", config.claudeModel.ifBlank { "claude-sonnet-4-20250514" })
                put("max_tokens", 1024)
                put("system", buildSystemPrompt())
                put("tools", toolsArray)
                put("messages", messages)
            }

            val req = Request.Builder()
                .url("https://api.anthropic.com/v1/messages")
                .addHeader("x-api-key", apiKey)
                .addHeader("anthropic-version", "2023-06-01")
                .addHeader("content-type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val responseJson = okHttp.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Claude API HTTP ${resp.code}: ${body.take(220)}")
                }
                JSONObject(body)
            }

            val contentArr = responseJson.optJSONArray("content") ?: JSONArray()
            messages.put(JSONObject().put("role", "assistant").put("content", contentArr))

            val toolResults = JSONArray()
            val textChunks = StringBuilder()

            for (i in 0 until contentArr.length()) {
                val block = contentArr.getJSONObject(i)
                when (block.optString("type")) {
                    "text" -> textChunks.append(block.optString("text"))
                    "tool_use" -> {
                        val toolUseId = block.optString("id")
                        val toolName = block.optString("name")
                        val inputObj = block.optJSONObject("input") ?: JSONObject()
                        val exec = toolExecutor.execute(toolName, inputObj, "Claude Agent")
                        val trace = ToolCallTrace(
                            toolName = toolName,
                            argsJson = inputObj.toString(),
                            resultText = exec.text,
                            success = exec.success,
                            piiRedactions = exec.piiRedactions,
                            durationMs = exec.durationMs
                        )
                        traces.add(trace)
                        callbacks.onToolTrace(trace)
                        toolResults.put(
                            JSONObject().apply {
                                put("type", "tool_result")
                                put("tool_use_id", toolUseId)
                                put("content", exec.text.take(3000))
                                put("is_error", !exec.success)
                            }
                        )
                    }
                }
            }

            if (textChunks.isNotEmpty()) {
                finalReply = textChunks.toString()
                callbacks.onStreamDelta(finalReply)
            }

            if (toolResults.length() == 0) {
                break
            } else {
                messages.put(JSONObject().put("role", "user").put("content", toolResults))
            }
        }

        AgentTurnResult(finalReply.ifBlank { "Completed tool execution." }, traces)
    }

    private suspend fun runOpenAiAgentTurn(
        userPrompt: String,
        conversationSummary: String,
        callbacks: AgentStepCallbacks
    ): AgentTurnResult = withContext(Dispatchers.IO) {
        val config = AppStateRegistry.config.value
        val apiKey = config.openAiApiKey.trim()
        if (apiKey.isEmpty()) {
            throw IllegalStateException(
                "Add your OpenAI API key in Connect -> AI Keys to chat with ChatGPT directly here, or connect ChatGPT over MCP URL, or switch to Built-in Gemini."
            )
        }

        val traces = mutableListOf<ToolCallTrace>()
        val toolsArray = JSONArray().apply {
            McpToolRegistry.allTools
                .filter { it.name !in config.disabledTools }
                .filter { !(config.readOnlyMode && it.isWriteAction) }
                .forEach { tool ->
                    put(
                        JSONObject().apply {
                            put("type", "function")
                            put("function", JSONObject().apply {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", JSONObject(tool.inputSchemaJson))
                            })
                        }
                    )
                }
        }

        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", buildSystemPrompt()))
            val contentText = if (conversationSummary.isNotBlank()) {
                "Recent context:\n$conversationSummary\n\nUser request: $userPrompt"
            } else {
                userPrompt
            }
            put(JSONObject().put("role", "user").put("content", contentText))
        }

        var finalReply = ""
        for (step in 1..MAX_AGENT_STEPS) {
            val payload = JSONObject().apply {
                put("model", config.openAiModel.ifBlank { "gpt-4o-mini" })
                put("messages", messages)
                put("tools", toolsArray)
            }

            val req = Request.Builder()
                .url("https://api.openai.com/v1/chat/completions")
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val responseJson = okHttp.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("OpenAI API HTTP ${resp.code}: ${body.take(220)}")
                }
                JSONObject(body)
            }

            val msg = responseJson.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            messages.put(msg)

            val contentText = msg.optString("content", "")
            if (contentText.isNotBlank() && contentText != "null") {
                finalReply = contentText
                callbacks.onStreamDelta(finalReply)
            }

            val toolCalls = msg.optJSONArray("tool_calls")
            if (toolCalls == null || toolCalls.length() == 0) {
                break
            }

            for (i in 0 until toolCalls.length()) {
                val tc = toolCalls.getJSONObject(i)
                val callId = tc.optString("id")
                val fn = tc.getJSONObject("function")
                val toolName = fn.optString("name")
                val argsObj = runCatching { JSONObject(fn.optString("arguments", "{}")) }.getOrDefault(JSONObject())
                val exec = toolExecutor.execute(toolName, argsObj, "ChatGPT Agent")
                val trace = ToolCallTrace(
                    toolName = toolName,
                    argsJson = argsObj.toString(),
                    resultText = exec.text,
                    success = exec.success,
                    piiRedactions = exec.piiRedactions,
                    durationMs = exec.durationMs
                )
                traces.add(trace)
                callbacks.onToolTrace(trace)
                messages.put(
                    JSONObject().apply {
                        put("role", "tool")
                        put("tool_call_id", callId)
                        put("content", exec.text.take(3000))
                    }
                )
            }
        }

        AgentTurnResult(finalReply.ifBlank { "Completed tool execution." }, traces)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Gemini model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary Gemini model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }
}
