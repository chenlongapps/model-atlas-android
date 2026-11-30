package io.github.chenlongapps.modelatlas.ai.tools.catalog

import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.ai.tools.ReadOnlyTool
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import io.github.chenlongapps.modelatlas.ai.tools.ToolSession
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import javax.inject.Inject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class GetModelBenchmarksTool @Inject constructor(private val repository: ModelRepository) : ReadOnlyTool {
    override val name = "get_model_benchmarks"
    override val description = "Get the local Atlas scores for a canonical model, including separate runs and unranked results."
    override val parameters = mapOf(
        "id" to canonicalModelIdParameter,
        "benchmark" to benchmarkParameter,
    ) + catalogPageParameters

    override suspend fun execute(arguments: JsonObject, session: ToolSession): ToolResult {
        val page = arguments.catalogPageRequest(session, name) ?: return ToolResult.Failure(ToolError.INVALID_CURSOR)
        val id = requireNotNull(arguments.textArgument("id"))
        val model = session.detail(repository, id)
            ?: return ToolResult.Failure(ToolError.NOT_FOUND)
        val benchmark = arguments.textArgument("benchmark")
        val scores = model.benchmarks?.let { rows ->
            if (benchmark == null) rows else rows.filter {
                it.benchmarkId == benchmark || it.name.equals(benchmark, ignoreCase = true)
            }
        }
        return catalogPage(page, "benchmarks", scores, metadata = {
            put("id", model.id)
            put("name", model.name)
            put("source", model.source)
            put("fetched_at_epoch_millis", model.fetchedAtEpochMillis)
        }, display = { rows ->
            AssistantDataComponent.BenchmarkScores(
                rows.map { BenchmarkScoreRow(model.id, model.name, it.copy(description = null)) },
            )
        }, encode = ModelBenchmark::toToolRow)
    }
}

private fun ModelBenchmark.toToolRow() = buildJsonObject {
    put("benchmark_id", benchmarkId)
    put("name", name)
    put("score", score)
    put("score_text", scoreText)
    put("metric", metric)
    put("unit", unit)
    put("higher_is_better", higherIsBetter)
    put("version", version)
    put("definition_version", benchmarkDefinitionVersion)
    put("variant", variant)
    put("dataset", dataset)
    put("harness", harness)
    put("reasoning_effort", reasoningEffort)
    put("tools_enabled", toolsEnabled)
    put("source", source)
    put("source_type", sourceType)
    put("date", date)
}
