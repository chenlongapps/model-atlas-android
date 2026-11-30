package io.github.chenlongapps.modelatlas.ai.tools

import io.github.chenlongapps.modelatlas.ai.LlmToolDefinition
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put

internal interface LlmTool {
    val name: String
    val description: String
    val parameters: Map<String, ToolParameter>

    val definition: LlmToolDefinition
        get() = LlmToolDefinition(name, description, buildJsonObject {
            put("type", "object")
            put("properties", JsonObject(parameters.mapValues { it.value.schema }))
            put("additionalProperties", false)
            val required = parameters.filterValues { it.required }.keys
            if (required.isNotEmpty()) put("required", buildJsonArray { required.forEach { add(it) } })
        })

    /** 仅接收通过参数规范校验的对象。 */
    suspend fun execute(arguments: JsonObject): ToolResult
}

internal sealed interface ToolResult {
    data class Success(val data: JsonElement, val count: Int? = null, val truncated: Boolean = false) : ToolResult
    data class Failure(val error: ToolError) : ToolResult

    fun toContent(): String = buildJsonObject {
        put("ok", this@ToolResult is Success)
        when (val result = this@ToolResult) {
            is Success -> put("data", result.data)
            is Failure -> put("error", buildJsonObject {
                put("code", result.error.name.lowercase())
                put("message", result.error.description)
            })
        }
    }.toString()
}

internal enum class ToolError(val description: String) {
    UNKNOWN_TOOL("This tool is not registered."),
    INVALID_ARGUMENTS("Arguments must match the tool's parameter schema."),
    NOT_FOUND("No local model has this canonical ID."),
    QUERY_FAILED("The local query failed."),
    TIMEOUT("The local query timed out."),
    RESULT_TOO_LARGE("The result exceeded the size limit. Narrow the query or lower the limit."),
}
