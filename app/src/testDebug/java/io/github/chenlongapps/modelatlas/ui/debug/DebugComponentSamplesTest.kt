package io.github.chenlongapps.modelatlas.ui.debug

import io.github.chenlongapps.modelatlas.ai.tools.AssistantComponentType
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelDetailOffering
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPriceTier
import io.github.chenlongapps.modelatlas.data.model.ModelDetailProvider
import io.github.chenlongapps.modelatlas.data.model.ModelPriceSummary
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.repository.BenchmarkRepository
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DebugComponentSamplesTest {
    @Test fun localRecordsPopulateEachComponentWithoutChangingSourceValues() = runTest {
        val price = ModelDetailPrice(input = 0.0, tiers = listOf(
            ModelDetailPriceTier("context", 100_000, ModelDetailPrice(output = 0.1)),
        ))
        val catalog = listOf(
            ModelSummary("lab/new", "Newest"),
            ModelSummary("lab/next", "Next"),
            ModelSummary("lab/third", "Third"),
            ModelSummary("lab/one", "One"),
            ModelSummary("lab/two", "Two"),
            ModelSummary("lab/priced", "Priced", price = ModelPriceSummary("p", "Provider", false, input = 0.0)),
        )
        val scores = listOf(
            ModelBenchmark("Different benchmark", score = null, scoreText = "899 ± 18"),
            ModelBenchmark("Evaluation", 92.5, unit = "%", benchmarkId = "eval"),
        )
        val first = ModelDetail(
            "lab/one", "One", metadata = ModelDetailMetadata(openWeights = false, contextLimitTokens = 32_768),
            fetchedAtEpochMillis = 1, benchmarks = scores,
        )
        val second = ModelDetail(
            "lab/two", "Two", fetchedAtEpochMillis = 1, benchmarks = listOf(scores.last().copy(score = 85.0)),
        )
        val priced = ModelDetail(
            "lab/priced", "Priced", fetchedAtEpochMillis = 1,
            providers = listOf(ModelDetailProvider("p", "Provider", null, listOf(
                offering("p/tier-only", price.copy(input = null)),
                offering("p/priced", price),
            ))),
        )
        val board = BenchmarkBoard(
            "eval-v1", "eval", "Evaluation", "1", "accuracy", "%", null, null, true, 0.0, 100.0,
            listOf(
                BenchmarkBoardEntry("1", first.id, first.name, "lab", 92.5, null, 1),
                BenchmarkBoardEntry("2", second.id, second.name, "lab", 85.0, null, 2),
            ),
        )
        val repository = LocalModels(catalog, listOf(first, second, priced))

        val samples = readDebugComponentSamples(repository, boards(board.copy(rankings = emptyList()), board))

        assertEquals(DebugComponentSection.entries.toSet(), samples.keys)
        assertEquals(AssistantComponentType.entries.toSet(), samples.values.map { it.type }.toSet())
        assertEquals(catalog.take(3), (samples.getValue(DebugComponentSection.MODEL_LIST) as AssistantDataComponent.ModelList).models)
        val detail = samples.getValue(DebugComponentSection.MODEL_DETAIL) as AssistantDataComponent.ModelDetail
        assertEquals(first.id, detail.id)
        assertEquals(first.metadata, detail.metadata)
        assertEquals(board, (samples.getValue(DebugComponentSection.BENCHMARK_RANKING) as AssistantDataComponent.BenchmarkRanking).board)
        val single = samples.getValue(DebugComponentSection.BENCHMARK_SCORES_SINGLE) as AssistantDataComponent.BenchmarkScores
        assertEquals(scores, single.rows.map { it.benchmark })
        val multi = samples.getValue(DebugComponentSection.BENCHMARK_SCORES_MULTI) as AssistantDataComponent.BenchmarkScores
        assertEquals(listOf(first.id, second.id), multi.rows.map { it.modelId })
        assertEquals(listOf(92.5, 85.0), multi.rows.map { it.benchmark.score })
        val quote = (samples.getValue(DebugComponentSection.API_PRICE_COMPARISON) as AssistantDataComponent.ApiPriceComparison).rows.single()
        assertEquals(priced.id, quote.modelId)
        assertEquals("Provider", quote.providerName)
        assertEquals("p/priced", quote.offeringId)
        assertEquals(0.0, quote.basePrice?.input)
        assertNull(quote.basePrice?.output)
        assertNull(quote.basePrice?.tiers)
        assertEquals(listOf(first.id, second.id, "lab/new", "lab/next", "lab/third", priced.id), repository.detailReads)
    }

    @Test fun missingDataLeavesOnlyAvailableComponents() = runTest {
        val model = ModelSummary("lab/model", "Model")
        val detail = ModelDetail(
            model.id, model.name, fetchedAtEpochMillis = 1,
            benchmarks = listOf(ModelBenchmark("Unranked score", score = null, scoreText = "899 ± 18")),
        )

        val samples = readDebugComponentSamples(LocalModels(listOf(model), listOf(detail)), boards())

        assertEquals(setOf(
            DebugComponentSection.MODEL_LIST,
            DebugComponentSection.MODEL_DETAIL,
            DebugComponentSection.BENCHMARK_SCORES_SINGLE,
        ), samples.keys)
    }

    @Test fun anEmptyCatalogProducesNoSamples() = runTest {
        val repository = LocalModels(emptyList(), emptyList())
        val benchmarkRepository = object : BenchmarkRepository {
            override fun observeBoards(reconcileBenchmarks: Boolean) = error("No models to rank")
        }

        assertEquals(emptyMap<DebugComponentSection, AssistantDataComponent>(), readDebugComponentSamples(repository, benchmarkRepository))
        assertEquals(emptyList<String>(), repository.detailReads)
    }

    private fun boards(vararg boards: BenchmarkBoard) = object : BenchmarkRepository {
        override fun observeBoards(reconcileBenchmarks: Boolean) = flowOf(boards.toList()).also {
            assertFalse(reconcileBenchmarks)
        }
    }

    private fun offering(id: String, price: ModelDetailPrice) =
        ModelDetailOffering(id, id, ModelDetailMetadata(), null, price, null, null, null, "models.dev", 1)

    private class LocalModels(
        private val summaries: List<ModelSummary>,
        private val details: List<ModelDetail>,
    ) : ModelRepository {
        val detailReads = mutableListOf<String>()

        override fun observeModels() = flowOf(summaries)

        override fun observeModelDetail(id: String, reconcileBenchmarks: Boolean) = flowOf(
            details.firstOrNull { it.id == id },
        ).also {
            assertFalse(reconcileBenchmarks)
            detailReads += id
        }

        override suspend fun hasLocalCatalog(): Boolean = error("The gallery must not initialize the catalog")
        override suspend fun refresh(): Boolean = error("The gallery must not refresh the catalog")
    }
}
