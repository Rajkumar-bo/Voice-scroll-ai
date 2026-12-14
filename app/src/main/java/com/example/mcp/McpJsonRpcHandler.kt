package com.example.mcp

import com.example.ai.AutonomousWorkflowEngine
import com.example.data.AppStateRegistry
import com.example.data.AuditLogEntry
import com.example.data.OAuthScope
import org.json.JSONArray
import org.json.JSONObject

/**
 * Model Context Protocol (MCP) JSON-RPC 2.0 dispatcher supporting Streamable HTTP and SSE clients
 * (Claude.ai, Claude Desktop, ChatGPT Connectors, Gemini CLI, Cursor).
 */
class McpJsonRpcHandler(private val toolExecutor: McpToolExecutor) {

    companion object {
        const val PROTOCOL_VERSION = "2025-03-26"
        const val SERVER_NAME = "android-remote-control-mcp"
        const val SERVER_VERSION = "1.0.0"
    }

    suspend fun handleMessage(
        rawJson: String,
        clientSource: String,
        grantedScopes: Set<OAuthScope>? = null
    ): String? {
        val start = System.currentTimeMillis()
        val request = try {
            JSONObject(rawJson)
        } catch (e: Exception) {
            return errorResponse(JSONObject.NULL, -32700, "Parse error: ${e.localizedMessage}").toString()
        }

        val id = if (request.has("id")) request.get("id") else null
        val method = request.optString("method", "")
        val params = request.optJSONObject("params") ?: JSONObject()

        // JSON-RPC notifications have no id and expect no response payload (HTTP 202)
        if (id == null) {
            logProtocolCall(clientSource, method.ifBlank { "notification" }, "Notification acknowledged", start)
            return null
        }

        val response = when (method) {
            "initialize" -> {
                val clientProto = params.optString("protocolVersion", PROTOCOL_VERSION)
                val result = JSONObject().apply {
                    put("protocolVersion", clientProto.ifBlank { PROTOCOL_VERSION })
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
                        "⚡ LIVE SCREEN INTERACTION ENGINE: On-device Android Remote Control MCP server featuring instantaneous live screen interaction (live_screen_interact, click_live_node, get_live_screen_state, read_screen, tap, type_text, scroll, press_back). ALWAYS prefer live screen interaction tools over screenshots — they operate directly on the live Android accessibility UI tree with ZERO vision credits, exact @nodeId coordinates, and sub-50ms latency. Screenshot capturing is a slow secondary fallback that consumes high tokens and should NOT be used for live interaction. Every live tap, slide, scroll, or back action renders real-time visual touch ripples and navigation badges directly on the phone display."
                    )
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
                McpToolRegistry.allTools
                    .filter { it.name !in config.disabledTools }
                    .filter { !(config.readOnlyMode && it.isWriteAction) }
                    .filter { tool ->
                        if (grantedScopes == null) true
                        else if (tool.isWriteAction) OAuthScope.TOOLS_WRITE in grantedScopes
                        else OAuthScope.TOOLS_READ in grantedScopes
                    }
                    .forEach { tool ->
                        toolsArr.put(
                            JSONObject().apply {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("inputSchema", JSONObject(tool.inputSchemaJson))
                            }
                        )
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
                        else -> return errorResponse(id, -32602, "Unknown prompt: $name").toString()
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

        return response.toString()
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
