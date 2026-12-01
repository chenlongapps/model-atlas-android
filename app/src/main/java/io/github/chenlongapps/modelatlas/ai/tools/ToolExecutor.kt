package io.github.chenlongapps.modelatlas.ai.tools

import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class ToolArgumentSummary(val field: String, val value: String?)
internal data class ToolInvocation(val name: String?, val arguments: List<ToolArgumentSummary> = emptyList())

internal class PreparedToolCall(
    val call: LlmToolCall,
    val tool: LlmTool?,
    val arguments: JsonObject?,
    val invocation: ToolInvocation,
) {
    val canRunInParallel get() = tool is ReadOnlyTool
}

internal class ToolExecutor @Inject constructor(
    private val registry: ToolRegistry,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
) {
    val definitions get() = registry.definitions

    suspend fun execute(
        call: LlmToolCall,
        session: ToolSession = ToolSession(),
        onStart: (ToolInvocation) -> Unit,
    ): ToolResult {
        val prepared = prepare(call)
        onStart(prepared.invocation)
        return execute(prepared, session)
    }

    fun prepare(call: LlmToolCall): PreparedToolCall {
        val tool = registry[call.name]
        val arguments = tool?.let { validate(it, call.arguments) }
        val summary = arguments?.map { (key, value) ->
            val display = if (tool.parameters.getValue(key).showValue) {
                when (value) {
                    is JsonArray -> value.joinToString(", ") { (it as JsonPrimitive).content }
                    is JsonPrimitive -> value.content
                    else -> value.toString()
                }
            } else null
            ToolArgumentSummary(key, display)
        }.orEmpty()
        return PreparedToolCall(call, tool, arguments, ToolInvocation(tool?.name, summary))
    }

    suspend fun execute(prepared: PreparedToolCall, session: ToolSession): ToolResult {
        val tool = prepared.tool ?: return ToolResult.Failure(ToolError.UNKNOWN_TOOL)
        val arguments = prepared.arguments ?: return ToolResult.Failure(ToolError.INVALID_ARGUMENTS)
        return try {
            val result = withTimeoutOrNull(TOOL_TIMEOUT_MILLIS) {
                withContext(dispatcher) {
                    val raw = tool.execute(arguments, session)
                    val result = if (raw is ToolResult.Success) {
                        raw.copy(dataRef = session.referenceFor(raw.displayData))
                    } else raw
                    if (result.toContent().encodeToByteArray().size > MAX_TOOL_RESULT_BYTES) {
                        ToolResult.Failure(ToolError.RESULT_TOO_LARGE)
                    } else result
                }
            } ?: ToolResult.Failure(ToolError.TIMEOUT)
            session.record(result)
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ToolResult.Failure(ToolError.QUERY_FAILED)
        }
    }

    private fun validate(tool: LlmTool, raw: String): JsonObject? {
        if (raw.length > MAX_ARGUMENT_CHARS) return null
        val arguments = try {
            Json.parseToJsonElement(raw) as? JsonObject ?: return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (arguments.keys.any { it !in tool.parameters }) return null
        if (tool.parameters.any { (name, parameter) ->
                arguments[name]?.let { !parameter.accepts(it) } ?: parameter.required
            }
        ) return null
        return arguments
    }

    private companion object {
        const val TOOL_TIMEOUT_MILLIS = 15_000L
        const val MAX_ARGUMENT_CHARS = 4_096
    }
}

internal const val MAX_TOOL_RESULT_BYTES = 16 * 1024
