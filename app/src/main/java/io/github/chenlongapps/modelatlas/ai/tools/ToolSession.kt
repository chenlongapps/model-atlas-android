package io.github.chenlongapps.modelatlas.ai.tools

import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.repository.BenchmarkRepository
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import java.util.UUID
import kotlinx.coroutines.flow.first

/** 一次生成（含其工具循环）独占；从不从历史消息恢复引用。工具串行执行。 */
internal class ToolSession {
    private val displayData = mutableMapOf<String, AssistantDataComponent>()
    private var displayedCount = 0
    private var models: List<ModelSummary>? = null
    private var boards: List<BenchmarkBoard>? = null
    private val details = mutableMapOf<String, ModelDetail?>()

    suspend fun models(repository: ModelRepository): List<ModelSummary> =
        models ?: repository.observeModels().first().also { models = it }

    suspend fun boards(repository: BenchmarkRepository): List<BenchmarkBoard> =
        boards ?: repository.observeBoards(reconcileBenchmarks = false).first().also { boards = it }

    suspend fun detail(repository: ModelRepository, id: String): ModelDetail? {
        if (details.containsKey(id)) return details[id]
        return repository.observeModelDetail(id, reconcileBenchmarks = false).first().also { details[id] = it }
    }

    fun referenceFor(data: AssistantDataComponent?): String? =
        data?.takeIf { it.isDisplayable() }?.let { "data_${UUID.randomUUID()}" }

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
