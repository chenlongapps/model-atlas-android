package io.github.chenlongapps.modelatlas.ui.debug

import io.github.chenlongapps.modelatlas.ai.tools.ApiPriceRow
import io.github.chenlongapps.modelatlas.ai.tools.AssistantComponentType
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.data.repository.BenchmarkRepository
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import kotlinx.coroutines.flow.first

internal enum class DebugComponentSection(val id: String, val type: AssistantComponentType) {
    MODEL_LIST("model_list", AssistantComponentType.MODEL_LIST),
    MODEL_DETAIL("model_detail", AssistantComponentType.MODEL_DETAIL),
    BENCHMARK_RANKING("benchmark_ranking", AssistantComponentType.BENCHMARK_RANKING),
    BENCHMARK_SCORES_SINGLE("benchmark_scores_single", AssistantComponentType.BENCHMARK_SCORES),
    BENCHMARK_SCORES_MULTI("benchmark_scores_multi", AssistantComponentType.BENCHMARK_SCORES),
    API_PRICE_COMPARISON("api_price_comparison", AssistantComponentType.API_PRICE_COMPARISON),
}

private const val SAMPLE_SIZE = 3

internal suspend fun readDebugComponentSamples(
    models: ModelRepository,
    benchmarks: BenchmarkRepository,
): Map<DebugComponentSection, AssistantDataComponent> {
    val catalog = models.observeModels().first()
    if (catalog.isEmpty()) return emptyMap()

    val modelList = catalog.take(SAMPLE_SIZE)
    val boards = benchmarks.observeBoards(reconcileBenchmarks = false).first()
    val board = boards.firstOrNull { it.rankings.size >= 2 }
        ?: boards.firstOrNull { it.rankings.isNotEmpty() }
    val rankedRows = board?.rankings.orEmpty().take(SAMPLE_SIZE)
    val rankedIds = rankedRows.map { it.modelId }
    val listIds = modelList.map { it.id }
    val pricedIds = catalog.asSequence()
        .filter { it.price?.input != null || it.price?.output != null }
        .take(SAMPLE_SIZE)
        .map { it.id }
        .toList()
    val details = (rankedIds + listIds + pricedIds).distinct().mapNotNull { id ->
        models.observeModelDetail(id, reconcileBenchmarks = false).first()
    }
    val scoreDetails = details.filter { !it.benchmarks.isNullOrEmpty() }
    val rankedScores = scoreDetails.filter { it.id in rankedIds }.flatMap { detail ->
        detail.scoreRows(2) { it.benchmarkId == board?.benchmarkId }
    }
    val multiScores = if (rankedScores.distinctBy { it.modelId }.size >= 2) rankedScores else {
        scoreDetails.take(SAMPLE_SIZE).flatMap { it.scoreRows(2) }
    }
    val prices = details.sortedByDescending { it.id in pricedIds }.flatMap { detail ->
        detail.providers.asSequence()
            .flatMap { provider ->
                provider.offerings.asSequence().mapNotNull { offering ->
                    val price = offering.price ?: return@mapNotNull null
                    if (price.input == null && price.output == null) return@mapNotNull null
                    ApiPriceRow(detail.id, detail.name, provider.name, offering.id, price.copy(tiers = null))
                }
            }
            .take(2)
            .toList()
    }.take(2 * SAMPLE_SIZE)

    return buildMap {
        put(DebugComponentSection.MODEL_LIST, AssistantDataComponent.ModelList(modelList))
        details.firstOrNull()?.let { model ->
            put(DebugComponentSection.MODEL_DETAIL, AssistantDataComponent.ModelDetail(
                model.id, model.name, model.metadata, model.license, model.parameters,
            ))
        }
        board?.let {
            put(DebugComponentSection.BENCHMARK_RANKING, AssistantDataComponent.BenchmarkRanking(
                it.copy(rankings = rankedRows),
            ))
        }
        scoreDetails.firstOrNull()?.let {
            put(DebugComponentSection.BENCHMARK_SCORES_SINGLE, AssistantDataComponent.BenchmarkScores(
                it.scoreRows(SAMPLE_SIZE),
            ))
        }
        if (multiScores.distinctBy { it.modelId }.size >= 2) {
            put(DebugComponentSection.BENCHMARK_SCORES_MULTI, AssistantDataComponent.BenchmarkScores(multiScores))
        }
        if (prices.isNotEmpty()) {
            put(DebugComponentSection.API_PRICE_COMPARISON, AssistantDataComponent.ApiPriceComparison(prices))
        }
    }
}

private fun ModelDetail.scoreRows(
    limit: Int,
    matches: (ModelBenchmark) -> Boolean = { true },
): List<BenchmarkScoreRow> = benchmarks.orEmpty().asSequence()
    .filter(matches)
    .take(limit)
    .map { BenchmarkScoreRow(id, name, it) }
    .toList()
