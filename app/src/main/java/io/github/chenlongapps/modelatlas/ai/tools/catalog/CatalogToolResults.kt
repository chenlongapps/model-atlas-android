package io.github.chenlongapps.modelatlas.ai.tools.catalog

import io.github.chenlongapps.modelatlas.ai.tools.MAX_CATALOG_ROWS
import io.github.chenlongapps.modelatlas.ai.tools.ToolParameter
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

private const val DEFAULT_LIMIT = 10

internal val canonicalModelIdParameter = ToolParameter.text(
    "Exact canonical model ID from search_models or get_benchmark_ranking.", 256, required = true,
)
internal val benchmarkParameter = ToolParameter.text("Benchmark definition ID or full benchmark name.", 256)
internal val catalogLimitParameter = ToolParameter.integer(
    "Maximum number of returned rows. Defaults to $DEFAULT_LIMIT.", 1, MAX_CATALOG_ROWS.toLong(),
)

internal fun JsonObject.textArgument(key: String) = get(key)?.jsonPrimitive?.content?.trim()
internal fun JsonObject.catalogLimit() = get("limit")?.jsonPrimitive?.long?.toInt() ?: DEFAULT_LIMIT

internal fun <T> catalogPage(
    field: String,
    matches: List<T>?,
    limit: Int,
    metadata: JsonObjectBuilder.() -> Unit = {},
    encode: (T) -> JsonObject,
): ToolResult.Success {
    val total = matches?.size ?: 0
    val rows = matches?.take(limit)?.map(encode)
    val returned = rows?.size ?: 0
    val truncated = returned < total
    return ToolResult.Success(buildJsonObject {
        metadata()
        put("total_matches", total)
        put("returned_count", returned)
        put("truncated", truncated)
        put(field, rows?.let(::JsonArray) ?: JsonNull)
    }, total, truncated)
}
