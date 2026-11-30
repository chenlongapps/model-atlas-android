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
    suspend fun execute(arguments: JsonObject, session: ToolSession): ToolResult
}

/** 独立读取本地数据，可与同批其他只读调用并行。 */
internal interface ReadOnlyTool : LlmTool

internal sealed interface ToolResult {
    data class Success(
        val data: JsonElement,
        val count: Int? = null,
        val truncated: Boolean = false,
        val displayData: AssistantDataComponent? = null,
        val dataRef: String? = null,
    ) : ToolResult
    data class Displayed(val component: AssistantDataComponent, val rows: Int, val truncated: Boolean) : ToolResult
    data class Failure(val error: ToolError) : ToolResult

    fun toContent(compact: Boolean = false): String = buildJsonObject {
        put("ok", this@ToolResult !is Failure)
        when (val result = this@ToolResult) {
            is Success -> {
                if (compact) {
                    put("compacted", true)
                    put("data", JsonObject((result.data as? JsonObject).orEmpty().filterKeys {
                        it in CompactResultFields
                    }))
                } else {
                    put("data", result.data)
                }
                result.dataRef?.let {
                    put("data_ref", it)
                    put("component_type", requireNotNull(result.displayData).type.wireName)
                }
            }
            is Displayed -> put("data", buildJsonObject {
                put("displayed_rows", result.rows)
                put("truncated", result.truncated)
            })
            is Failure -> put("error", buildJsonObject {
                put("code", result.error.name.lowercase())
                put("message", result.error.description)
            })
        }
    }.toString()
}

private val CompactResultFields = setOf("total_matches", "returned_count", "truncated", "next_cursor")

internal enum class ToolError(val description: String) {
    UNKNOWN_TOOL("This tool is not registered."),
    INVALID_ARGUMENTS("Arguments must match the tool's parameter schema."),
    INVALID_CURSOR("Use a next_cursor from the same tool and filters in this turn, or omit cursor to start again."),
    NOT_FOUND("No local model has this canonical ID."),
    QUERY_FAILED("The local query failed."),
    TIMEOUT("The local query timed out."),
    RESULT_TOO_LARGE("The result exceeded the size limit. Try a narrower query."),
    INVALID_DATA_REFERENCE("Use data_ref values from successful displayable queries in this turn."),
    INCOMPATIBLE_DATA("All references must match the requested component_type."),
    DISPLAY_LIMIT("No more native data components can be inserted in this turn; continue with text."),
}
