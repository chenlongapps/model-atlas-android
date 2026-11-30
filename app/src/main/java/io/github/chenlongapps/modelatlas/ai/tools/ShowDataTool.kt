package io.github.chenlongapps.modelatlas.ai.tools

import javax.inject.Inject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

internal class ShowDataTool @Inject constructor() : LlmTool {
    override val name = NAME
    override val description =
        "Insert a native data component at this point in the answer, after any text in this response. " +
            "Use only data_ref values returned earlier in the current turn whose component_type matches. " +
            "Only benchmark_scores and api_price_comparison accept multiple refs, in display order. " +
            "api_price_comparison displays base input and output prices only. " +
            "Leave room for this call within the tool budget. Do not repeat the displayed rows in Markdown."
    override val parameters = mapOf(
        "component_type" to ToolParameter.choice("Native component type.", AssistantComponentType.entries.map { it.wireName }),
        "data_refs" to ToolParameter.references(MAX_COMPONENT_REFERENCES),
        "limit" to ToolParameter.integer(
            "Maximum rows to show across the references. Defaults to $MAX_COMPONENT_ROWS.", 1, MAX_COMPONENT_ROWS.toLong(),
        ),
    )

    override suspend fun execute(arguments: JsonObject, session: ToolSession): ToolResult {
        val type = AssistantComponentType.entries.first {
            it.wireName == arguments.getValue("component_type").jsonPrimitive.content
        }
        return session.show(
            type = type,
            refs = arguments.getValue("data_refs").jsonArray.map { it.jsonPrimitive.content },
            limit = arguments["limit"]?.jsonPrimitive?.int ?: MAX_COMPONENT_ROWS,
        )
    }

    companion object {
        const val NAME = "show_data"
    }
}
