package io.github.chenlongapps.modelatlas.ai.tools

import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.repository.BenchmarkRepository
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 一次生成独占；只读工具共享已获取的投影，展示动作由编排器串行执行。 */
internal class ToolSession {
    internal data class PageQuery(val tool: String, val filters: JsonObject)
    private data class PagePosition(val query: PageQuery, val offset: Int)

    private val displayData = ConcurrentHashMap<String, AssistantDataComponent>()
    private val cursors = ConcurrentHashMap<String, PagePosition>()
    private var displayedCount = 0
    private val models = SnapshotRead<List<ModelSummary>>()
    private val boards = SnapshotRead<List<BenchmarkBoard>>()
    private val details = ConcurrentHashMap<String, SnapshotRead<ModelDetail?>>()

    suspend fun models(repository: ModelRepository): List<ModelSummary> =
        models.get { repository.observeModels().first() }

    suspend fun boards(repository: BenchmarkRepository): List<BenchmarkBoard> =
        boards.get { repository.observeBoards(reconcileBenchmarks = false).first() }

    suspend fun detail(repository: ModelRepository, id: String): ModelDetail? =
        details.computeIfAbsent(id) { SnapshotRead() }
            .get { repository.observeModelDetail(id, reconcileBenchmarks = false).first() }

    fun pageOffset(query: PageQuery, cursor: String): Int? =
        cursors[cursor]?.takeIf { it.query == query }?.offset

    fun nextCursor(query: PageQuery, offset: Int): String =
        "page_${UUID.randomUUID()}".also { cursors[it] = PagePosition(query, offset) }

    fun referenceFor(data: AssistantDataComponent?): String? =
        data?.takeIf { it.isDisplayable() }?.let { "data_${UUID.randomUUID()}" }

    /** 同一页或展示内容可获得多个临时引用，为循环检测比较它们实际指向的值。 */
    fun comparableArguments(tool: String, arguments: JsonObject): Map<String, Any> =
        arguments.mapValues { (name, value) ->
            when {
                name == "cursor" && value is JsonPrimitive ->
                    cursors[value.content]?.takeIf { it.query.tool == tool } ?: value
                tool == ShowDataTool.NAME && name == "data_refs" && value is JsonArray ->
                    value.map { ref -> if (ref is JsonPrimitive) displayData[ref.content] ?: ref else ref }
                else -> value
            }
        }

    fun record(result: ToolResult) {
        when (result) {
            is ToolResult.Success -> result.dataRef?.let { displayData[it] = requireNotNull(result.displayData) }
            is ToolResult.Displayed -> displayedCount++
            is ToolResult.Failure -> Unit
        }
    }

    fun show(type: AssistantComponentType, refs: List<String>, limit: Int): ToolResult {
        if (displayedCount >= MAX_COMPONENTS) return ToolResult.Failure(ToolError.DISPLAY_LIMIT)
        val multipleRefs = type == AssistantComponentType.BENCHMARK_SCORES || type == AssistantComponentType.API_PRICE_COMPARISON
        if (!multipleRefs && refs.size != 1) return ToolResult.Failure(ToolError.INVALID_ARGUMENTS)
        val sources = refs.map { displayData[it] ?: return ToolResult.Failure(ToolError.INVALID_DATA_REFERENCE) }
        if (sources.any { it.type != type }) return ToolResult.Failure(ToolError.INCOMPATIBLE_DATA)

        val component: AssistantDataComponent
        val rows: Int
        val available: Int
        when (val first = sources.first()) {
            is AssistantDataComponent.ModelDetail -> {
                component = first
                rows = 1
                available = 1
            }
            is AssistantDataComponent.ModelList -> {
                val selected = first.models.take(limit)
                component = first.copy(models = selected)
                rows = selected.size
                available = first.models.size
            }
            is AssistantDataComponent.BenchmarkRanking -> {
                val selected = first.board.rankings.take(limit)
                component = first.copy(board = first.board.copy(rankings = selected))
                rows = selected.size
                available = first.board.rankings.size
            }
            is AssistantDataComponent.BenchmarkScores -> {
                val combined = sources.flatMap { (it as AssistantDataComponent.BenchmarkScores).rows }
                val selected = combined.take(limit)
                component = first.copy(rows = selected)
                rows = selected.size
                available = combined.size
            }
            is AssistantDataComponent.ApiPriceComparison -> {
                val combined = sources.flatMap { (it as AssistantDataComponent.ApiPriceComparison).rows }
                val selected = combined.take(limit)
                component = first.copy(rows = selected)
                rows = selected.size
                available = combined.size
            }
        }
        return ToolResult.Displayed(component, rows, truncated = rows < available)
    }
}

/** 同一个键只读一次，连 null 也缓存；失败或取消的读取可由后续调用重新执行。 */
private class SnapshotRead<T> {
    private class Value<T>(val value: T)

    private val mutex = Mutex()
    private var cached: Value<T>? = null

    suspend fun get(read: suspend () -> T): T = mutex.withLock {
        val current = cached ?: Value(read()).also { cached = it }
        current.value
    }
}

internal const val MAX_COMPONENTS = 5
internal const val MAX_COMPONENT_REFERENCES = 4
internal const val MAX_COMPONENT_ROWS = 10
internal const val MAX_CATALOG_ROWS = 20

private fun String.validModelId() = length in 1..256 && isNotBlank() && none(Char::isISOControl)
private fun <T> List<T>.validRows(check: (T) -> Boolean) = size in 1..MAX_CATALOG_ROWS && all(check)

private fun AssistantDataComponent.isDisplayable(): Boolean = when (this) {
    is AssistantDataComponent.ModelList -> models.validRows {
        it.id.validModelId() && it.name.isNotBlank()
    }
    is AssistantDataComponent.ModelDetail -> id.validModelId() && name.isNotBlank()
    is AssistantDataComponent.BenchmarkRanking -> board.name.isNotBlank() && board.rankings.validRows {
        it.modelId.validModelId() && it.modelName.isNotBlank() && it.rank?.let { rank -> rank > 0 } == true &&
            it.score?.isFinite() == true
    }
    is AssistantDataComponent.BenchmarkScores -> rows.validRows {
        it.modelId.validModelId() && it.modelName.isNotBlank() && it.benchmark.name.isNotBlank() &&
            (it.benchmark.score?.isFinite() ?: !it.benchmark.scoreText.isNullOrBlank())
    }
    is AssistantDataComponent.ApiPriceComparison -> rows.validRows {
        it.modelId.validModelId() && it.modelName.isNotBlank() && it.providerName.isNotBlank() &&
            it.offeringId.isNotBlank() && it.basePrice?.hasValidAmounts() != false
    }
}

private fun ModelDetailPrice.hasValidAmounts() =
    listOfNotNull(input, output, cacheRead, cacheWrite, reasoning, inputAudio, outputAudio)
        .all { it.isFinite() && it >= 0 }
