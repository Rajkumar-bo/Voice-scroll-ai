package com.example.ai

import org.json.JSONObject
import java.util.Locale

enum class AgentIntentCategory(
    val label: String,
    val badgeEmoji: String
) {
    ACCESSIBILITY_ACTION("Screen Action", "👆"),
    APP_WORKFLOW("App & Workflow", "⚡"),
    SYSTEM_STATUS("Device & Status", "🔋"),
    MCP_TOOL_QUERY("Files & Shell", "🛠️"),
    CONVERSATIONAL("Agent Query", "✨")
}

data class ParsedSpeechIntent(
    val id: String = java.util.UUID.randomUUID().toString(),
    val rawTranscript: String,
    val normalizedCommand: String,
    val category: AgentIntentCategory,
    val actionLabel: String,
    val suggestedToolName: String?,
    val extractedArgs: Map<String, String> = emptyMap(),
    val confidence: Float,
    val isFinal: Boolean,
    val refinedByGemini: Boolean = false,
    val suggestedPrompt: String,
    val rationale: String = ""
)

data class SpeechIntentRefinementResult(
    val intent: ParsedSpeechIntent,
    val geminiError: String? = null
)

/**
 * Real-time deterministic + Gemini-refinable Speech-to-Intent parser for the Built-In AI Agent Console.
 * Runs synchronously on partial speech callbacks (<1ms) to render live intent previews, and merges
 * seamlessly with structured JSON output from Gemini via Firebase AI Logic on final utterances.
 */
object AgentSpeechIntentParser {

    private val FILLER_PREFIX_REGEX = Regex(
        "^(?:hey\\s+)?(?:gemini|agent|assistant|claude|chatgpt|please|can you|could you|would you|go ahead and|just)\\s+",
        RegexOption.IGNORE_CASE
    )

    private val TAP_REGEX = Regex(
        "^(?:tap|click|press|select|hit|push|touch)(?:\\s+(?:on|the|button))?\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )

    private val TYPE_REGEX = Regex(
        "^(?:type|enter|write|input|fill(?:\\s+in)?)(?:\\s+the\\s+text)?\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )

    private val SCROLL_REGEX = Regex(
        "^(?:scroll|swipe|move|flick)\\s+(up|down|left|right)(?:\\s+(?:twice|two times|2 times|three times|3 times|again))?$",
        RegexOption.IGNORE_CASE
    )

    private val LAUNCH_APP_REGEX = Regex(
        "^(?:open|launch|start|switch to|go to)\\s+(.+?)(?:\\s+app)?$",
        RegexOption.IGNORE_CASE
    )

    private val WEB_SEARCH_REGEX = Regex(
        "^(?:search(?:\\s+(?:the\\s+)?web|\\s+google)?|google|look up)\\s+(?:for\\s+)?(.+)$",
        RegexOption.IGNORE_CASE
    )

    private val MACRO_REGEX = Regex(
        "^(?:run|play|execute|replay|trigger)\\s+(?:the\\s+)?(?:gesture\\s+)?(?:macro|workflow|playbook)\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )

    private val SCREEN_SEARCH_REGEX = Regex(
        "^(?:find|locate|look for|search screen for)\\s+(.+?)(?:\\s+on(?:\\s+the)?\\s+screen)?$",
        RegexOption.IGNORE_CASE
    )

    private val SHELL_REGEX = Regex(
        "^(?:run|execute)\\s+(?:shell|terminal|termux|command)\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )

    fun normalizeTranscript(raw: String): String {
        var cleaned = raw.trim().replace(Regex("\\s+"), " ")
        repeat(3) {
            val next = cleaned.replaceFirst(FILLER_PREFIX_REGEX, "").trim()
            if (next == cleaned) return@repeat
            cleaned = next
        }
        return cleaned.ifBlank { raw.trim() }
    }

    fun parseStreamingIntent(
        rawTranscript: String,
        isFinal: Boolean,
        savedMacroNames: List<String> = emptyList()
    ): ParsedSpeechIntent? {
        val raw = rawTranscript.trim()
        if (raw.isBlank()) return null

        val normalized = normalizeTranscript(raw)
        val lower = normalized.lowercase(Locale.ROOT)
        val certaintyBoost = if (isFinal) 0.06f else 0f

        // 1. Direct Gesture / Playbook Macro match
        MACRO_REGEX.matchEntire(lower)?.let { match ->
            val spokenName = match.groupValues[1].trim()
            val matchedMacro = savedMacroNames.firstOrNull {
                it.equals(spokenName, ignoreCase = true) ||
                    it.contains(spokenName, ignoreCase = true) ||
                    spokenName.contains(it, ignoreCase = true)
            }
            val targetName = matchedMacro ?: spokenName
            return ParsedSpeechIntent(
                rawTranscript = raw,
                normalizedCommand = normalized,
                category = AgentIntentCategory.APP_WORKFLOW,
                actionLabel = if (matchedMacro != null) "Run Macro: $matchedMacro" else "Run Workflow / Macro",
                suggestedToolName = "play_gesture_macro",
                extractedArgs = mapOf("macro" to targetName),
                confidence = (if (matchedMacro != null) 0.90f else 0.78f) + certaintyBoost,
                isFinal = isFinal,
                suggestedPrompt = "Run the saved gesture macro named \"$targetName\".",
                rationale = "Matched voice command to macro playback"
            )
        }

        // 2. Navigation hardware / global keys
        when {
            lower == "go back" || lower == "back" || lower == "press back" || lower == "navigate back" -> {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.ACCESSIBILITY_ACTION,
                    actionLabel = "Press Back",
                    suggestedToolName = "press_back",
                    confidence = (0.91f + certaintyBoost).coerceAtMost(0.99f),
                    isFinal = isFinal,
                    suggestedPrompt = "Press the Android Back button.",
                    rationale = "Direct global navigation command"
                )
            }
            lower == "go home" || lower == "home" || lower == "home screen" || lower == "press home" -> {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.ACCESSIBILITY_ACTION,
                    actionLabel = "Go to Home Screen",
                    suggestedToolName = "press_home",
                    confidence = (0.91f + certaintyBoost).coerceAtMost(0.99f),
                    isFinal = isFinal,
                    suggestedPrompt = "Navigate to the Android Home screen.",
                    rationale = "Direct global navigation command"
                )
            }
            lower == "recents" || lower == "recent apps" || lower == "app switcher" || lower == "open recents" -> {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.ACCESSIBILITY_ACTION,
                    actionLabel = "Open Recent Apps",
                    suggestedToolName = "press_recents",
                    confidence = (0.89f + certaintyBoost).coerceAtMost(0.98f),
                    isFinal = isFinal,
                    suggestedPrompt = "Open the Recent Apps switcher.",
                    rationale = "Direct global navigation command"
                )
            }
            lower.contains("notification shade") || lower == "open notifications" || lower == "pull down notifications" -> {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.ACCESSIBILITY_ACTION,
                    actionLabel = "Open Notification Shade",
                    suggestedToolName = "open_notifications",
                    confidence = (0.88f + certaintyBoost).coerceAtMost(0.98f),
                    isFinal = isFinal,
                    suggestedPrompt = "Pull down the system notification shade.",
                    rationale = "System shade gesture command"
                )
            }
            lower.contains("lock screen") || lower == "lock the phone" || lower == "lock device" -> {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.ACCESSIBILITY_ACTION,
                    actionLabel = "Lock Screen",
                    suggestedToolName = "lock_screen",
                    confidence = (0.89f + certaintyBoost).coerceAtMost(0.98f),
                    isFinal = isFinal,
                    suggestedPrompt = "Lock the device screen.",
                    rationale = "System power/lock command"
                )
            }
        }

        // 3. Scroll / Swipe
        SCROLL_REGEX.matchEntire(lower)?.let { match ->
            val dir = match.groupValues[1].lowercase(Locale.ROOT)
            val count = when {
                lower.contains("three") || lower.contains("3") -> "3"
                lower.contains("twice") || lower.contains("two") || lower.contains("2") -> "2"
                else -> "1"
            }
            val args = buildMap {
                put("direction", dir)
                if (count != "1") put("repeat", count)
            }
            return ParsedSpeechIntent(
                rawTranscript = raw,
                normalizedCommand = normalized,
                category = AgentIntentCategory.ACCESSIBILITY_ACTION,
                actionLabel = "Scroll ${dir.replaceFirstChar { it.uppercase() }}" + if (count != "1") " ($count×)" else "",
                suggestedToolName = "scroll",
                extractedArgs = args,
                confidence = (0.89f + certaintyBoost).coerceAtMost(0.98f),
                isFinal = isFinal,
                suggestedPrompt = if (count == "1") {
                    "Scroll $dir on the current screen."
                } else {
                    "Scroll $dir $count times on the current screen."
                },
                rationale = "Live directional scroll gesture"
            )
        }

        // 4. Tap / Click UI element
        TAP_REGEX.matchEntire(normalized)?.let { match ->
            val target = match.groupValues[1].trim()
            if (target.isNotEmpty()) {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.ACCESSIBILITY_ACTION,
                    actionLabel = "Tap \"$target\"",
                    suggestedToolName = "click_live_node",
                    extractedArgs = mapOf("target" to target),
                    confidence = (0.86f + certaintyBoost).coerceAtMost(0.97f),
                    isFinal = isFinal,
                    suggestedPrompt = "Inspect the live screen and tap on \"$target\".",
                    rationale = "Targets interactive node matching spoken label"
                )
            }
        }

        // 5. Type text
        TYPE_REGEX.matchEntire(normalized)?.let { match ->
            val text = match.groupValues[1].trim()
            if (text.isNotEmpty()) {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.ACCESSIBILITY_ACTION,
                    actionLabel = "Type Text",
                    suggestedToolName = "type_text",
                    extractedArgs = mapOf("text" to text),
                    confidence = (0.86f + certaintyBoost).coerceAtMost(0.97f),
                    isFinal = isFinal,
                    suggestedPrompt = "Type \"$text\" into the currently focused input field.",
                    rationale = "Direct Accessibility text injection"
                )
            }
        }

        // 6. Read / Inspect screen
        if (lower.contains("what is on") && lower.contains("screen") ||
            lower.contains("read") && lower.contains("screen") ||
            lower.contains("scan") && lower.contains("screen") ||
            lower == "describe screen" ||
            lower == "screen state"
        ) {
            return ParsedSpeechIntent(
                rawTranscript = raw,
                normalizedCommand = normalized,
                category = AgentIntentCategory.SYSTEM_STATUS,
                actionLabel = "Read Live Screen",
                suggestedToolName = "get_live_screen_state",
                confidence = (0.90f + certaintyBoost).coerceAtMost(0.98f),
                isFinal = isFinal,
                suggestedPrompt = "Read what is currently displayed on my screen using live screen state.",
                rationale = "Zero-credit live UI hierarchy inspection"
            )
        }

        SCREEN_SEARCH_REGEX.matchEntire(normalized)?.let { match ->
            val query = match.groupValues[1].trim()
            return ParsedSpeechIntent(
                rawTranscript = raw,
                normalizedCommand = normalized,
                category = AgentIntentCategory.ACCESSIBILITY_ACTION,
                actionLabel = "Find \"$query\" on Screen",
                suggestedToolName = "find_nodes",
                extractedArgs = mapOf("query" to query),
                confidence = (0.84f + certaintyBoost).coerceAtMost(0.95f),
                isFinal = isFinal,
                suggestedPrompt = "Find UI elements matching \"$query\" on the current screen.",
                rationale = "Live Accessibility node search"
            )
        }

        // 7. Take screenshot (explicit user request)
        if (lower.contains("screenshot") || lower.contains("screen shot") || lower.contains("capture screen")) {
            return ParsedSpeechIntent(
                rawTranscript = raw,
                normalizedCommand = normalized,
                category = AgentIntentCategory.ACCESSIBILITY_ACTION,
                actionLabel = "Capture Screenshot",
                suggestedToolName = "take_screenshot",
                confidence = (0.89f + certaintyBoost).coerceAtMost(0.97f),
                isFinal = isFinal,
                suggestedPrompt = "Take a screenshot of the current screen.",
                rationale = "Explicit screenshot capture request"
            )
        }

        // 8. Hardware & Device Status (Battery, Notifications, Clipboard, Flashlight, Volume, Media)
        when {
            lower.contains("battery") || lower.contains("device info") || lower.contains("phone status") -> {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.SYSTEM_STATUS,
                    actionLabel = "Check Device & Battery",
                    suggestedToolName = "get_device_info",
                    confidence = (0.90f + certaintyBoost).coerceAtMost(0.98f),
                    isFinal = isFinal,
                    suggestedPrompt = "Check my device info, battery level, and active system status.",
                    rationale = "Hardware & battery telemetry lookup"
                )
            }
            lower.contains("notification") || lower.contains("unread message") || lower.contains("alerts") -> {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.SYSTEM_STATUS,
                    actionLabel = "Read Active Notifications",
                    suggestedToolName = "get_notifications",
                    confidence = (0.88f + certaintyBoost).coerceAtMost(0.97f),
                    isFinal = isFinal,
                    suggestedPrompt = "Check my active notifications and summarize what is unread.",
                    rationale = "Notification listener inspection"
                )
            }
            lower.contains("clipboard") || lower.contains("copied") -> {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.SYSTEM_STATUS,
                    actionLabel = "Inspect Clipboard",
                    suggestedToolName = "clipboard_control",
                    extractedArgs = mapOf("action" to "get"),
                    confidence = (0.86f + certaintyBoost).coerceAtMost(0.96f),
                    isFinal = isFinal,
                    suggestedPrompt = "Read the current clipboard contents.",
                    rationale = "Clipboard read operation"
                )
            }
            lower.contains("flashlight") || lower.contains("torch") -> {
                val turnOff = lower.contains("off") || lower.contains("disable")
                val stateArg = if (turnOff) "off" else if (lower.contains("on") || lower.contains("enable")) "on" else "toggle"
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.SYSTEM_STATUS,
                    actionLabel = "Flashlight ${stateArg.replaceFirstChar { it.uppercase() }}",
                    suggestedToolName = "toggle_flashlight",
                    extractedArgs = mapOf("state" to stateArg),
                    confidence = (0.90f + certaintyBoost).coerceAtMost(0.98f),
                    isFinal = isFinal,
                    suggestedPrompt = "Turn the device flashlight $stateArg.",
                    rationale = "Hardware flashlight toggle"
                )
            }
            lower.contains("volume") || lower == "mute" || lower == "unmute" -> {
                val action = when {
                    lower.contains("mute") && !lower.contains("unmute") -> "mute"
                    lower.contains("down") || lower.contains("lower") || lower.contains("quieter") -> "down"
                    else -> "up"
                }
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.SYSTEM_STATUS,
                    actionLabel = "Volume ${action.replaceFirstChar { it.uppercase() }}",
                    suggestedToolName = "volume_control",
                    extractedArgs = mapOf("action" to action),
                    confidence = (0.86f + certaintyBoost).coerceAtMost(0.96f),
                    isFinal = isFinal,
                    suggestedPrompt = "Adjust device volume: $action.",
                    rationale = "Audio stream volume control"
                )
            }
            lower.contains("pause music") || lower.contains("play music") || lower.contains("next track") ||
                lower.contains("next song") || lower.contains("previous song") || lower.contains("stop music") -> {
                val mediaAction = when {
                    lower.contains("next") -> "next"
                    lower.contains("previous") -> "previous"
                    lower.contains("pause") || lower.contains("stop") -> "pause"
                    else -> "play"
                }
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.APP_WORKFLOW,
                    actionLabel = "Media: ${mediaAction.replaceFirstChar { it.uppercase() }}",
                    suggestedToolName = "media_control",
                    extractedArgs = mapOf("action" to mediaAction),
                    confidence = (0.88f + certaintyBoost).coerceAtMost(0.97f),
                    isFinal = isFinal,
                    suggestedPrompt = "Control media playback: $mediaAction.",
                    rationale = "Active media session control"
                )
            }
            lower.contains("installed apps") || lower.contains("list apps") || lower.contains("my apps") -> {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.SYSTEM_STATUS,
                    actionLabel = "List Installed Apps",
                    suggestedToolName = "list_installed_apps",
                    confidence = (0.89f + certaintyBoost).coerceAtMost(0.97f),
                    isFinal = isFinal,
                    suggestedPrompt = "List my installed Android apps.",
                    rationale = "Package inventory lookup"
                )
            }
            lower.contains("current app") || lower.contains("what app is open") -> {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.SYSTEM_STATUS,
                    actionLabel = "Get Foreground App",
                    suggestedToolName = "get_current_app",
                    confidence = (0.89f + certaintyBoost).coerceAtMost(0.97f),
                    isFinal = isFinal,
                    suggestedPrompt = "Check which app is currently in the foreground.",
                    rationale = "Active window package check"
                )
            }
        }

        // 9. Web search
        WEB_SEARCH_REGEX.matchEntire(normalized)?.let { match ->
            val query = match.groupValues[1].trim()
            if (query.isNotEmpty()) {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.APP_WORKFLOW,
                    actionLabel = "Web Search: \"$query\"",
                    suggestedToolName = "web_search",
                    extractedArgs = mapOf("query" to query),
                    confidence = (0.86f + certaintyBoost).coerceAtMost(0.96f),
                    isFinal = isFinal,
                    suggestedPrompt = "Run a web search for \"$query\".",
                    rationale = "Direct browser / search intent"
                )
            }
        }

        // 10. Shell / Termux command
        SHELL_REGEX.matchEntire(normalized)?.let { match ->
            val cmd = match.groupValues[1].trim()
            if (cmd.isNotEmpty()) {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.MCP_TOOL_QUERY,
                    actionLabel = "Run Shell Command",
                    suggestedToolName = "run_shell",
                    extractedArgs = mapOf("command" to cmd),
                    confidence = (0.85f + certaintyBoost).coerceAtMost(0.95f),
                    isFinal = isFinal,
                    suggestedPrompt = "Execute shell command: $cmd",
                    rationale = "Workspace / shell MCP invocation"
                )
            }
        }

        // 11. Open / Launch App or System Settings
        LAUNCH_APP_REGEX.matchEntire(normalized)?.let { match ->
            val target = match.groupValues[1].trim()
            val targetLower = target.lowercase(Locale.ROOT)
            if (targetLower.contains("settings") || targetLower == "wifi" || targetLower == "wi-fi" ||
                targetLower == "bluetooth" || targetLower == "accessibility"
            ) {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.APP_WORKFLOW,
                    actionLabel = "Open System Settings ($target)",
                    suggestedToolName = "open_system_settings",
                    extractedArgs = mapOf("panel" to target),
                    confidence = (0.87f + certaintyBoost).coerceAtMost(0.97f),
                    isFinal = isFinal,
                    suggestedPrompt = "Open Android system settings for $target.",
                    rationale = "System settings deep link"
                )
            }
            if (target.length in 2..40) {
                return ParsedSpeechIntent(
                    rawTranscript = raw,
                    normalizedCommand = normalized,
                    category = AgentIntentCategory.APP_WORKFLOW,
                    actionLabel = "Launch \"$target\"",
                    suggestedToolName = "launch_app",
                    extractedArgs = mapOf("app" to target),
                    confidence = (0.85f + certaintyBoost).coerceAtMost(0.96f),
                    isFinal = isFinal,
                    suggestedPrompt = "Launch the $target app.",
                    rationale = "Application package launch intent"
                )
            }
        }

        // 12. Conversational / Multi-step Gemini AI Agent Command fallback
        val wordCount = normalized.split(' ').count { it.isNotBlank() }
        val baseConfidence = (0.58f + (wordCount.coerceAtMost(8) * 0.03f) + certaintyBoost).coerceIn(0.55f, 0.88f)
        return ParsedSpeechIntent(
            rawTranscript = raw,
            normalizedCommand = normalized,
            category = AgentIntentCategory.CONVERSATIONAL,
            actionLabel = "Gemini MCP Command",
            suggestedToolName = null,
            extractedArgs = emptyMap(),
            confidence = baseConfidence,
            isFinal = isFinal,
            suggestedPrompt = normalized.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
            },
            rationale = if (isFinal) "Multi-step or natural language request for Gemini" else "Streaming natural speech..."
        )
    }

    /**
     * Parses structured JSON produced by Gemini (`Firebase.ai` with `responseSchema`) into a refined [ParsedSpeechIntent].
     */
    fun parseGeminiIntentJson(
        jsonString: String,
        rawTranscript: String,
        fallbackPreview: ParsedSpeechIntent?
    ): ParsedSpeechIntent? {
        val obj = runCatching { JSONObject(jsonString) }.getOrNull() ?: return null
        val categoryName = obj.optString("category", "").trim().uppercase(Locale.ROOT)
        val category = AgentIntentCategory.entries.firstOrNull { it.name == categoryName }
            ?: fallbackPreview?.category
            ?: AgentIntentCategory.CONVERSATIONAL

        val actionLabel = obj.optString("action_label", "").trim()
            .ifBlank { fallbackPreview?.actionLabel ?: "Gemini MCP Command" }

        val toolNameRaw = obj.optString("suggested_tool", "").trim()
        val suggestedToolName = if (toolNameRaw.isBlank() || toolNameRaw.equals("null", ignoreCase = true)) {
            fallbackPreview?.suggestedToolName
        } else {
            toolNameRaw
        }

        val argsJsonStr = obj.optString("arguments_json", "{}").trim()
        val extractedArgs = parseArgsObject(argsJsonStr).ifEmpty {
            fallbackPreview?.extractedArgs ?: emptyMap()
        }

        val rawConfidence = obj.optDouble("confidence", Double.NaN)
        val confidence = if (rawConfidence.isNaN()) {
            (fallbackPreview?.confidence ?: 0.85f).coerceIn(0.1f, 0.99f)
        } else {
            rawConfidence.toFloat().coerceIn(0.05f, 0.99f)
        }

        val suggestedPrompt = obj.optString("suggested_prompt", "").trim()
            .ifBlank { fallbackPreview?.suggestedPrompt ?: normalizeTranscript(rawTranscript) }

        val rationale = obj.optString("rationale", "").trim()
            .ifBlank { fallbackPreview?.rationale ?: "Structured by Gemini AI" }

        return ParsedSpeechIntent(
            id = fallbackPreview?.id ?: java.util.UUID.randomUUID().toString(),
            rawTranscript = rawTranscript,
            normalizedCommand = normalizeTranscript(rawTranscript),
            category = category,
            actionLabel = actionLabel,
            suggestedToolName = suggestedToolName,
            extractedArgs = extractedArgs,
            confidence = confidence,
            isFinal = true,
            refinedByGemini = true,
            suggestedPrompt = suggestedPrompt,
            rationale = rationale
        )
    }

    private fun parseArgsObject(argsJsonStr: String): Map<String, String> {
        if (argsJsonStr.isBlank() || argsJsonStr == "{}" || argsJsonStr.equals("null", ignoreCase = true)) {
            return emptyMap()
        }
        val obj = runCatching { JSONObject(argsJsonStr) }.getOrNull() ?: return emptyMap()
        val out = linkedMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.opt(key)?.toString()?.trim().orEmpty()
            if (value.isNotEmpty() && !value.equals("null", ignoreCase = true)) {
                out[key] = value.take(64)
            }
        }
        return out
    }
}
