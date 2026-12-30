package com.example.mcp

import com.example.ai.AutonomousWorkflowEngine
import com.example.data.AppStateRegistry
import com.example.data.AuditLogEntry
import com.example.data.OAuthScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

/**
 * Model Context Protocol (MCP) JSON-RPC 2.0 dispatcher supporting Streamable HTTP, JSON-RPC batching,
 * and SSE clients (Claude.ai, Claude Desktop, ChatGPT Connectors, Gemini CLI, Cursor).
 */
class McpJsonRpcHandler(
    private val toolExecutor: McpToolExecutor,
    private val onExternalClientInitialized: ((clientDisplayName: String) -> Unit)? = null
) {

    companion object {
        const val PROTOCOL_VERSION = "2025-03-26"
        val SUPPORTED_PROTOCOL_VERSIONS = setOf("2025-06-18", "2025-03-26", "2024-11-05")
        const val SERVER_NAME = "android-remote-control-mcp"
        const val SERVER_VERSION = "1.0.0"

        fun negotiateProtocolVersion(requested: String?): String {
            val trimmed = requested?.trim().orEmpty()
            return if (trimmed in SUPPORTED_PROTOCOL_VERSIONS) trimmed else PROTOCOL_VERSION
        }

        // Pre-parsed once at startup so tools/list responds in <1ms without reparsing 85+ JSON schemas.
        // Strips keywords rejected by strict AI connector schema validators (e.g. Gemini FunctionDeclaration).
        private val cachedToolEntries: List<Pair<com.example.data.McpToolDescriptor, JSONObject>> by lazy {
            McpToolRegistry.allTools.map { tool ->
                val sanitizedSchema = sanitizeSchemaForUniversalClients(JSONObject(tool.inputSchemaJson))
                tool to JSONObject().apply {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("inputSchema", sanitizedSchema)
                }
            }
        }

        private fun sanitizeSchemaForUniversalClients(schema: JSONObject): JSONObject {
            schema.remove("additionalProperties")
            schema.remove("\$schema")
            val props = schema.optJSONObject("properties")
            if (props != null) {
                val keys = props.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    props.optJSONObject(key)?.let { sanitizeSchemaForUniversalClients(it) }
                }
            }
            val items = schema.optJSONObject("items")
            if (items != null) {
                sanitizeSchemaForUniversalClients(items)
            }
            return schema
        }
    }

    suspend fun executeToolDirect(
        toolName: String,
        args: JSONObject,
        clientSource: String
    ): ToolExecutionResult = toolExecutor.execute(toolName, args, clientSource)

    suspend fun handleMessage(
        rawJson: String,
        clientSource: String,
        grantedScopes: Set<OAuthScope>? = null
    ): String? {
        val trimmed = rawJson.trim()
        if (trimmed.startsWith("[")) {
            val batch = try {
                JSONArray(trimmed)
            } catch (e: Exception) {
                return errorResponse(JSONObject.NULL, -32700, "Parse error: ${e.localizedMessage}").toString()
            }
            if (batch.length() == 0) {
                return errorResponse(JSONObject.NULL, -32600, "Invalid Request: empty JSON-RPC batch").toString()
            }
            val items = (0 until batch.length()).map { batch.optJSONObject(it) }
            val allReadOnly = items.all { req ->
                if (req == null) return@all true
                val m = req.optString("method", "")
                if (m != "tools/call") return@all true
                val tName = req.optJSONObject("params")?.optString("name", "").orEmpty()
                McpToolRegistry.findByName(tName)?.isWriteAction == false
            }

            val responses: List<JSONObject?> = if (allReadOnly && items.size > 1) {
                coroutineScope {
                    items.map { req ->
                        async {
                            if (req == null) errorResponse(JSONObject.NULL, -32600, "Invalid Request")
                            else handleSingleObject(req, clientSource, grantedScopes)
                        }
                    }.awaitAll()
                }
            } else {
                items.map { req ->
                    if (req == null) errorResponse(JSONObject.NULL, -32600, "Invalid Request")
                    else handleSingleObject(req, clientSource, grantedScopes)
                }
            }

            val outArr = JSONArray()
            responses.forEach { if (it != null) outArr.put(it) }
            return if (outArr.length() == 0) null else outArr.toString()
        }

        val request = try {
            JSONObject(trimmed)
        } catch (e: Exception) {
            return errorResponse(JSONObject.NULL, -32700, "Parse error: ${e.localizedMessage}").toString()
        }
        return handleSingleObject(request, clientSource, grantedScopes)?.toString()
    }

    private suspend fun handleSingleObject(
        request: JSONObject,
        clientSource: String,
        grantedScopes: Set<OAuthScope>?
    ): JSONObject? {
        val start = System.currentTimeMillis()
        val rawId = if (request.has("id")) request.get("id") else null
        val id = if (rawId == null || rawId == JSONObject.NULL) null else rawId
        val method = request.optString("method", "")
        val params = request.optJSONObject("params") ?: JSONObject()

        // JSON-RPC notifications have missing/null id or notifications/* method and expect HTTP 202 with no JSON body
        if (id == null || method.startsWith("notifications/") || method == "initialized") {
            logProtocolCall(clientSource, method.ifBlank { "notification" }, "Notification acknowledged", start)
            return null
        }

        val response = when (method) {
            "initialize" -> {
                val clientProto = params.optString("protocolVersion", PROTOCOL_VERSION)
                val negotiatedProto = negotiateProtocolVersion(clientProto)
                val result = JSONObject().apply {
                    put("protocolVersion", negotiatedProto)
                    put("capabilities", JSONObject().apply {
                        put("tools", JSONObject().put("listChanged", true))
                        put("resources", JSONObject().put("subscribe", false).put("listChanged", false))
                        put("prompts", JSONObject().put("listChanged", false))
                    })
                    put("serverInfo", JSONObject().apply {
                        put("name", SERVER_NAME)
                        put("version", SERVER_VERSION)
                    })
                    put(
                        "instructions",
                        "⚡ ULTRA-FAST LIVE SCREEN INTERACTION & GESTURE ENGINE: On-device Android Remote Control MCP server featuring zero-vision accessibility automation, multi-step batching (batch_actions — execute up to 12 click/type/swipe/wait steps in ONE round-trip!), smart accessibility clicking (accessibility_node_click with semantic ACTION_CLICK + automatic touch fallback), touch gesture injection (inject_gesture), and sub-50ms screen tree reads (live_screen_interact, get_live_screen_state, read_screen). For maximum speed and accuracy: (1) chain deterministic multi-step flows with batch_actions in a single call, (2) use accessibility_node_click / inject_gesture with @nodeIds or text, (3) avoid screenshots unless visual pixels are strictly needed."
                    )
                }
                val clientName = params.optJSONObject("clientInfo")?.optString("name", "").orEmpty().trim()
                val isInternalDiagnostic = clientName.equals("claude-diagnostic", ignoreCase = true) ||
                    clientName.contains("loopback", ignoreCase = true) ||
                    clientName.contains("self-test", ignoreCase = true)
                if (!isInternalDiagnostic) {
                    onExternalClientInitialized?.invoke(clientName.ifBlank { clientSource }.take(48))
                }
                logProtocolCall(clientSource, method, "Client initialized", start)
                successResponse(id, result)
            }

            "ping" -> {
                logProtocolCall(clientSource, method, "pong", start)
                successResponse(id, JSONObject())
            }

            "tools/list" -> {
                val config = AppStateRegistry.config.value
                val toolsArr = JSONArray()
                cachedToolEntries.forEach { (tool, toolJson) ->
                    if (tool.name in config.disabledTools) return@forEach
                    if (config.readOnlyMode && tool.isWriteAction) return@forEach
                    if (grantedScopes != null) {
                        val ok = if (tool.isWriteAction) OAuthScope.TOOLS_WRITE in grantedScopes
                        else OAuthScope.TOOLS_READ in grantedScopes
                        if (!ok) return@forEach
                    }
                    toolsArr.put(toolJson)
                }
                logProtocolCall(clientSource, method, "Returned ${toolsArr.length()} tools", start)
                successResponse(id, JSONObject().put("tools", toolsArr))
            }

            "tools/call" -> {
                val toolName = params.optString("name", "")
                val toolArgs = params.optJSONObject("arguments") ?: JSONObject()
                val descriptor = McpToolRegistry.findByName(toolName)
                val requiredScope = if (descriptor?.isWriteAction == true) OAuthScope.TOOLS_WRITE else OAuthScope.TOOLS_READ
                if (grantedScopes != null && requiredScope !in grantedScopes) {
                    logDeniedScopeCall(clientSource, method, toolName, requiredScope, start)
                    errorResponse(id, -32003, "Insufficient OAuth scope for '$toolName': requires ${requiredScope.id}")
                } else {
                    val execResult = toolExecutor.execute(toolName, toolArgs, clientSource)

                    val contentArr = JSONArray().apply {
                        put(
                            JSONObject().apply {
                                put("type", "text")
                                put("text", execResult.text)
                            }
                        )
                        if (!execResult.imageBase64.isNullOrBlank()) {
                            put(
                                JSONObject().apply {
                                    put("type", "image")
                                    put("data", execResult.imageBase64)
                                    put("mimeType", execResult.imageMimeType ?: "image/jpeg")
                                }
                            )
                        }
                    }
                    val resultObj = JSONObject().apply {
                        put("content", contentArr)
                        put("isError", !execResult.success)
                    }
                    successResponse(id, resultObj)
                }
            }

            "resources/list" -> {
                if (grantedScopes != null && OAuthScope.RESOURCES !in grantedScopes) {
                    logDeniedScopeCall(clientSource, method, null, OAuthScope.RESOURCES, start)
                    errorResponse(id, -32003, "Insufficient OAuth scope: requires ${OAuthScope.RESOURCES.id}")
                } else {
                    val arr = JSONArray().apply {
                        put(resourceDesc("android://screen/live", "Live Interactive Screen State", "Structured clickable/editable elements and @nodeIds in real time with 0 vision credits", "application/json"))
                        put(resourceDesc("android://screen/tree", "Active Screen Tree", "Compact token-optimized UI hierarchy", "text/plain"))
                        put(resourceDesc("android://browser/page", "Active Browser Page", "Current browser URL, chrome controls, links, and form inputs", "text/plain"))
                        put(resourceDesc("android://device/info", "Device Telemetry", "Battery, model, network, and status JSON", "application/json"))
                        put(resourceDesc("android://notifications/active", "Active Notifications", "Current status bar notifications (PII redacted)", "application/json"))
                        put(resourceDesc("android://workspace/files", "On-Device Project Workspace", "Saved app projects, files, and available sandboxed shell commands", "application/json"))
                        put(resourceDesc("android://vfs/mounts", "Sandboxed VFS Mounts & Quotas", "Virtual mounts (/projects, /scratch, /exports, /snapshots), storage quota, snapshots, and recent VFS activity", "application/json"))
                        put(resourceDesc("android://device/search_sources", "Phone & APK Search Sources", "Mounted phone folders (SAF), visible installed APKs, and searchable phone scopes", "application/json"))
                        put(resourceDesc("android://agent/workflows", "Autonomous Gemini Workflows", "Live status and step traces of on-device Firebase AI automation runs", "application/json"))
                    }
                    logProtocolCall(clientSource, method, "Returned 9 resources", start)
                    successResponse(id, JSONObject().put("resources", arr))
                }
            }

            "resources/read" -> {
                if (grantedScopes != null && OAuthScope.RESOURCES !in grantedScopes) {
                    logDeniedScopeCall(clientSource, method, null, OAuthScope.RESOURCES, start)
                    errorResponse(id, -32003, "Insufficient OAuth scope: requires ${OAuthScope.RESOURCES.id}")
                } else {
                    val uri = params.optString("uri", "")
                    if (uri == "android://agent/workflows") {
                        val runs = AutonomousWorkflowEngine.listWorkflows()
                        val payload = JSONObject().apply {
                            put("count", runs.size)
                            put("workflows", JSONArray().apply {
                                runs.forEach { put(AutonomousWorkflowEngine.formatRunAsJson(it)) }
                            })
                        }.toString(2)
                        val contents = JSONArray().put(
                            JSONObject().apply {
                                put("uri", uri)
                                put("mimeType", "application/json")
                                put("text", payload)
                            }
                        )
                        logProtocolCall(clientSource, method, "Returned ${runs.size} autonomous workflows", start)
                        successResponse(id, JSONObject().put("contents", contents))
                    } else {
                        val tool = when (uri) {
                            "android://screen/live" -> "get_live_screen_state"
                            "android://screen/tree" -> "read_screen"
                            "android://browser/page" -> "browser_read_page"
                            "android://device/info" -> "get_device_info"
                            "android://notifications/active" -> "get_notifications"
                            "android://workspace/files" -> "get_workspace_info"
                            "android://vfs/mounts" -> "vfs_status"
                            "android://device/search_sources" -> "list_phone_folders"
                            else -> null
                        }
                        if (tool == null) {
                            errorResponse(id, -32602, "Unknown resource URI: $uri")
                        } else {
                            val exec = toolExecutor.execute(tool, JSONObject(), clientSource)
                            val contents = JSONArray().put(
                                JSONObject().apply {
                                    put("uri", uri)
                                    put("mimeType", if (uri.endsWith("tree") || uri.endsWith("page")) "text/plain" else "application/json")
                                    put("text", exec.text)
                                }
                            )
                            successResponse(id, JSONObject().put("contents", contents))
                        }
                    }
                }
            }

            "prompts/list" -> {
                if (grantedScopes != null && OAuthScope.PROMPTS !in grantedScopes) {
                    logDeniedScopeCall(clientSource, method, null, OAuthScope.PROMPTS, start)
                    errorResponse(id, -32003, "Insufficient OAuth scope: requires ${OAuthScope.PROMPTS.id}")
                } else {
                    val prompts = JSONArray().apply {
                        put(
                            JSONObject().apply {
                                put("name", "inspect_and_act")
                                put("description", "Inspect the current Android screen and perform a requested user goal step-by-step.")
                                put("arguments", JSONArray().put(
                                    JSONObject().put("name", "goal").put("description", "Task to accomplish on Android").put("required", true)
                                ))
                            }
                        )
                        put(
                            JSONObject().apply {
                                put("name", "summarize_notifications")
                                put("description", "Read and summarize unread Android notifications while preserving privacy.")
                                put("arguments", JSONArray())
                            }
                        )
                    }
                    successResponse(id, JSONObject().put("prompts", prompts))
                }
            }

            "prompts/get" -> {
                if (grantedScopes != null && OAuthScope.PROMPTS !in grantedScopes) {
                    logDeniedScopeCall(clientSource, method, null, OAuthScope.PROMPTS, start)
                    errorResponse(id, -32003, "Insufficient OAuth scope: requires ${OAuthScope.PROMPTS.id}")
                } else {
                    val name = params.optString("name", "")
                    val pArgs = params.optJSONObject("arguments") ?: JSONObject()
                    val text = when (name) {
                        "inspect_and_act" -> "First call read_screen to inspect the active Android UI, then accomplish this goal safely: ${pArgs.optString("goal", "describe the screen")}."
                        "summarize_notifications" -> "Call get_notifications and summarize urgent messages cleanly without exposing redacted placeholders."
                        else -> return errorResponse(id, -32602, "Unknown prompt: $name")
                    }
                    val messages = JSONArray().put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", JSONObject().put("type", "text").put("text", text))
                        }
                    )
                    successResponse(id, JSONObject().put("messages", messages))
                }
            }

            else -> errorResponse(id, -32601, "Method not found: $method")
        }

        return response
    }

    private fun resourceDesc(uri: String, name: String, desc: String, mime: String): JSONObject =
        JSONObject().apply {
            put("uri", uri)
            put("name", name)
            put("description", desc)
            put("mimeType", mime)
        }

    private fun successResponse(id: Any?, result: JSONObject): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id ?: JSONObject.NULL)
        put("result", result)
    }

    private fun errorResponse(id: Any?, code: Int, message: String): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id ?: JSONObject.NULL)
        put("error", JSONObject().apply {
            put("code", code)
            put("message", message)
        })
    }

    private fun logProtocolCall(source: String, method: String, summary: String, startMs: Long) {
        AppStateRegistry.recordAuditLog(
            AuditLogEntry(
                source = source,
                method = method,
                toolName = null,
                requestSummary = method,
                responseSummary = summary,
                durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                success = true
            )
        )
    }

    private fun logDeniedScopeCall(
        source: String,
        method: String,
        toolName: String?,
        requiredScope: OAuthScope,
        startMs: Long
    ) {
        AppStateRegistry.recordAuditLog(
            AuditLogEntry(
                source = source,
                method = method,
                toolName = toolName,
                requestSummary = toolName ?: method,
                responseSummary = "Denied: missing OAuth 2.1 scope ${requiredScope.id}",
                durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                success = false
            )
        )
    }
}
