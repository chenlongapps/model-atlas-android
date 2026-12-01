package io.github.chenlongapps.modelatlas.ai.tools.catalog

import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.ReadOnlyTool
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolParameter
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import io.github.chenlongapps.modelatlas.ai.tools.ToolSession
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.data.repository.BenchmarkRepository
import javax.inject.Inject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class GetBenchmarkRankingTool @Inject constructor(private val repository: BenchmarkRepository) : ReadOnlyTool {
    override val name = "get_benchmark_ranking"
    override val description = "Look up the local ranking for a benchmark ID or full name. Omit benchmark to discover boards, optionally by category. An ambiguous name returns board candidates."
    override val parameters = mapOf(
        "benchmark" to benchmarkParameter,
        "category" to ToolParameter.text(
            "Exact benchmark category, e.g. coding, multimodal, reasoning, science, agent, or composite.", 120, showValue = true,
        ),
    ) + catalogPageParameters

    override suspend fun execute(arguments: JsonObject, session: ToolSession): ToolResult {
        val page = arguments.catalogPageRequest(session, name) ?: return ToolResult.Failure(ToolError.INVALID_CURSOR)
        val benchmark = arguments.textArgument("benchmark")
        val category = arguments.textArgument("category")
        val boards = session.boards(repository).filter {
            category == null || it.category.equals(category, ignoreCase = true)
        }
        if (benchmark == null) return catalogPage(page, "benchmarks", boards, encode = BenchmarkBoard::toToolRow)

        val exactId = boards.find { it.benchmarkId == benchmark }
        val matches = exactId?.let(::listOf) ?: boards.filter { it.name.equals(benchmark, ignoreCase = true) }
        val board = matches.singleOrNull()
            ?: return catalogPage(page, "benchmarks", matches, encode = BenchmarkBoard::toToolRow)
        return catalogPage(page, "rankings", board.rankings, metadata = {
            put("benchmark", board.toToolRow())
        }, display = { rows ->
            AssistantDataComponent.BenchmarkRanking(board.copy(rankings = rows))
        }, encode = BenchmarkBoardEntry::toToolRow)
    }
}

private fun BenchmarkBoard.toToolRow() = buildJsonObject {
    put("benchmark_id", benchmarkId)
    put("name", name)
    put("category", category)
    put("version", version)
    put("metric", metric)
    put("unit", unit)
    put("higher_is_better", higherIsBetter)
    put("min_score", minScore)
    put("max_score", maxScore)
    put("description", description)
    put("ranked_count", rankings.size)
}

private fun BenchmarkBoardEntry.toToolRow() = buildJsonObject {
    put("rank", rank)
    put("model_id", modelId)
    put("model_name", modelName)
    put("score", score)
    put("version", version)
    put("reasoning_effort", reasoningEffort)
    put("variant", variant)
    put("harness", harness)
    put("dataset", dataset)
    put("tools_enabled", toolsEnabled)
    put("source", source)
    put("source_type", sourceType)
    put("date", date)
}
