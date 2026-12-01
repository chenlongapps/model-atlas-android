package io.github.chenlongapps.modelatlas.ai.tools.catalog

import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.MAX_CATALOG_ROWS
import io.github.chenlongapps.modelatlas.ai.tools.MAX_TOOL_RESULT_BYTES
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolParameter
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import io.github.chenlongapps.modelatlas.ai.tools.ToolSession
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

private const val DEFAULT_LIMIT = 10
// 为 ToolExecutor 附加的可选 data_ref 和 component_type 预留空间。
private const val REFERENCE_OVERHEAD_BYTES = 128
private const val CURSOR_PLACEHOLDER = "page_00000000-0000-0000-0000-000000000000"

internal val canonicalModelIdParameter = ToolParameter.text(
    "Exact canonical model ID from search_models or get_benchmark_ranking.", 256, required = true, showValue = true,
)
internal val benchmarkParameter = ToolParameter.text("Benchmark definition ID or full benchmark name.", 256, showValue = true)
internal val catalogPageParameters = mapOf(
    "limit" to ToolParameter.integer(
        "Maximum rows on this page. Defaults to $DEFAULT_LIMIT; large rows may reduce the page size.",
        1, MAX_CATALOG_ROWS.toLong(),
    ),
    "cursor" to ToolParameter.text(
        "Optional next_cursor from this tool in the current turn. Keep the same filters. Omit for the first page.",
        CURSOR_PLACEHOLDER.length,
    ),
)

internal fun JsonObject.textArgument(key: String) = get(key)?.jsonPrimitive?.content?.trim()

internal fun JsonObject.catalogPageRequest(session: ToolSession, tool: String): CatalogPageRequest? {
    val query = ToolSession.PageQuery(tool, JsonObject(this - "cursor" - "limit"))
    val cursor = get("cursor")?.jsonPrimitive?.content
    val offset = if (cursor == null) 0 else session.pageOffset(query, cursor) ?: return null
    val limit = get("limit")?.jsonPrimitive?.long?.toInt() ?: DEFAULT_LIMIT
    return CatalogPageRequest(session, query, offset, limit)
}

internal class CatalogPageRequest(
    private val session: ToolSession,
    private val query: ToolSession.PageQuery,
    val offset: Int,
    val limit: Int,
) {
    fun nextCursor(offset: Int) = session.nextCursor(query, offset)
}

internal fun <T> catalogPage(
    request: CatalogPageRequest,
    field: String,
    matches: List<T>?,
    metadata: JsonObjectBuilder.() -> Unit = {},
    display: (List<T>) -> AssistantDataComponent? = { null },
    encode: (T) -> JsonObject,
): ToolResult {
    val offset = request.offset
    val total = matches?.size ?: 0
    val candidates = matches?.subList(offset, offset + minOf(total - offset, request.limit))
    val pageMetadata = buildJsonObject(metadata)
    fun payload(rows: List<JsonObject>?, count: Int, truncated: Boolean, cursor: String?) = buildJsonObject {
        pageMetadata.forEach { (key, value) -> put(key, value) }
        put("total_matches", total)
        put("returned_count", count)
        put("truncated", truncated)
        if (cursor != null) put("next_cursor", cursor)
        put(field, rows?.let(::JsonArray) ?: JsonNull)
    }

    // 分开计算外层结构和每行的字节数，预留后续游标的空间。
    val emptyRows = candidates?.let { emptyList<JsonObject>() }
    val cursorReserve = CURSOR_PLACEHOLDER.takeIf { total - offset > 1 }
    var bytes = ToolResult.Success(payload(emptyRows, request.limit, false, cursorReserve)).toContent()
        .encodeToByteArray().size + REFERENCE_OVERHEAD_BYTES
    val encoded = mutableListOf<JsonObject>()
    for (candidate in candidates.orEmpty()) {
        val row = encode(candidate)
        bytes += row.toString().encodeToByteArray().size + if (encoded.isEmpty()) 0 else 1
        if (bytes > MAX_TOOL_RESULT_BYTES) break
        encoded += row
    }
    if (encoded.isEmpty() && (!candidates.isNullOrEmpty() || bytes > MAX_TOOL_RESULT_BYTES)) {
        return ToolResult.Failure(ToolError.RESULT_TOO_LARGE)
    }

    val end = offset + encoded.size
    val truncated = end < total
    val cursor = if (truncated) request.nextCursor(end) else null
    return ToolResult.Success(
        data = payload(encoded.takeIf { candidates != null }, encoded.size, truncated, cursor),
        count = encoded.size,
        truncated = truncated,
        displayData = display(candidates.orEmpty().take(encoded.size)),
    )
}
