package com.example.mcp

import com.example.data.McpToolDescriptor
import org.json.JSONArray
import org.json.JSONObject

enum class ParamType {
    STRING,
    INTEGER,
    NUMBER,
    BOOLEAN,
    ENUM
}

data class ToolParameterField(
    val name: String,
    val type: ParamType,
    val description: String,
    val required: Boolean,
    val enumValues: List<String> = emptyList(),
    val defaultValue: String? = null
)

/**
 * Parses an MCP tool's JSON Schema into dynamic form fields and converts
 * bidirectionally between form key-value maps and validated JSON argument objects.
 */
object McpSchemaParser {

    fun parseParameters(tool: McpToolDescriptor): List<ToolParameterField> {
        val root = runCatching { JSONObject(tool.inputSchemaJson) }.getOrNull() ?: return emptyList()
        val properties = root.optJSONObject("properties") ?: return emptyList()
        val requiredSet = mutableSetOf<String>()
        val reqArr = root.optJSONArray("required")
        if (reqArr != null) {
            for (i in 0 until reqArr.length()) {
                requiredSet.add(reqArr.optString(i))
            }
        }

        val fields = mutableListOf<ToolParameterField>()
        val keys = properties.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val propObj = properties.optJSONObject(key) ?: continue
            val enumArr = propObj.optJSONArray("enum")
            val enumVals = mutableListOf<String>()
            if (enumArr != null) {
                for (i in 0 until enumArr.length()) {
                    enumVals.add(enumArr.optString(i))
                }
            }

            val rawType = propObj.optString("type", "string").lowercase()
            val paramType = when {
                enumVals.isNotEmpty() -> ParamType.ENUM
                rawType == "boolean" -> ParamType.BOOLEAN
                rawType == "integer" -> ParamType.INTEGER
                rawType == "number" -> ParamType.NUMBER
                else -> ParamType.STRING
            }

            val defaultVal = if (propObj.has("default") && !propObj.isNull("default")) {
                propObj.opt("default")?.toString()
            } else {
                null
            }

            fields.add(
                ToolParameterField(
                    name = key,
                    type = paramType,
                    description = propObj.optString("description", ""),
                    required = key in requiredSet,
                    enumValues = enumVals,
                    defaultValue = defaultVal
                )
            )
        }
        return fields.sortedWith(compareByDescending<ToolParameterField> { it.required }.thenBy { it.name })
    }

    fun initialValuesFromSample(
        fields: List<ToolParameterField>,
        sampleArgsJson: String
    ): Map<String, String> {
        val sampleObj = runCatching { JSONObject(sampleArgsJson) }.getOrNull() ?: JSONObject()
        val map = linkedMapOf<String, String>()
        for (field in fields) {
            val fromSample = if (sampleObj.has(field.name) && !sampleObj.isNull(field.name)) {
                sampleObj.opt(field.name)?.toString()
            } else {
                null
            }
            val value = fromSample ?: field.defaultValue ?: ""
            if (value.isNotEmpty()) {
                map[field.name] = value
            }
        }
        return map
    }

    fun buildArgsJson(
        fields: List<ToolParameterField>,
        values: Map<String, String>
    ): JSONObject {
        val out = JSONObject()
        for (field in fields) {
            val raw = values[field.name]?.trim().orEmpty()
            if (raw.isEmpty()) continue
            when (field.type) {
                ParamType.BOOLEAN -> out.put(field.name, raw.equals("true", ignoreCase = true))
                ParamType.INTEGER -> {
                    raw.toIntOrNull()?.let { out.put(field.name, it) }
                        ?: raw.toDoubleOrNull()?.toInt()?.let { out.put(field.name, it) }
                }
                ParamType.NUMBER -> {
                    raw.toDoubleOrNull()?.let { out.put(field.name, it) }
                }
                ParamType.STRING, ParamType.ENUM -> out.put(field.name, raw)
            }
        }
        return out
    }

    fun parseJsonToValues(
        fields: List<ToolParameterField>,
        rawJson: String
    ): Result<Map<String, String>> {
        return runCatching {
            val trimmed = rawJson.trim().ifEmpty { "{}" }
            val obj = JSONObject(trimmed)
            val result = linkedMapOf<String, String>()
            for (field in fields) {
                if (obj.has(field.name) && !obj.isNull(field.name)) {
                    result[field.name] = obj.opt(field.name)?.toString().orEmpty()
                }
            }
            result
        }
    }

    fun prettyJson(rawJson: String): String {
        val trimmed = rawJson.trim().ifEmpty { "{}" }
        return runCatching {
            if (trimmed.startsWith("[")) JSONArray(trimmed).toString(2)
            else JSONObject(trimmed).toString(2)
        }.getOrDefault(trimmed)
    }

    fun formatJsonRpcCall(toolName: String, argsJson: String): String {
        val argsObj = runCatching { JSONObject(argsJson.ifBlank { "{}" }) }.getOrDefault(JSONObject())
        val rpc = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", "tools/call")
            put(
                "params",
                JSONObject().apply {
                    put("name", toolName)
                    put("arguments", argsObj)
                }
            )
        }
        return rpc.toString(2)
    }
}
