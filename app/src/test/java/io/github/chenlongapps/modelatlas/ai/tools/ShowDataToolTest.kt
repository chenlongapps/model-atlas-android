package io.github.chenlongapps.modelatlas.ai.tools

import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test

class ShowDataToolTest {
    private val catalog = FakeToolCatalog()
    private val benchmarks = FakeToolBenchmarks()
    private val executor = catalogExecutor(catalog, benchmarks)
    private val session = ToolSession()

    @Test fun allComponentsUseOnlyReturnedRowsAndReuseCatalogReads() = runTest {
        catalog.detail = catalog.detail.copy(benchmarks = catalog.detail.benchmarks.orEmpty() +
            ModelBenchmark("Unranked", null, scoreText = "899 ± 18", unit = "points"))
        val search = query("search_models", """{"query":"deepseek","limit":1}""")
        val detail = query("get_model_detail", ModelArgs)
        val scores = query("get_model_benchmarks", ModelArgs)
        val prices = query("get_model_prices", ModelArgs)
        val discovery = query("get_benchmark_ranking", """{"category":"coding"}""")
        val ranking = query("get_benchmark_ranking", """{"benchmark":"coding-v1","limit":2}""")

        val models = display(search) as AssistantDataComponent.ModelList
        assertEquals(listOf("deepseek/r1"), models.models.map { it.id })
        assertEquals(131_072L, models.models.single().contextLimitTokens)
        val model = display(detail) as AssistantDataComponent.ModelDetail
        assertEquals(BigDecimal("671.25"), model.parameters?.totalBillion)
        assertEquals(false, model.metadata.reasoning)
        val scoreRows = (display(scores) as AssistantDataComponent.BenchmarkScores).rows
        assertEquals(91.123456, scoreRows.first().benchmark.score)
        assertEquals("899 ± 18", scoreRows.last().benchmark.scoreText)
        val priceRows = (display(prices) as AssistantDataComponent.ApiPriceComparison).rows
        assertEquals(0.0, priceRows.first().basePrice?.input)
        assertNull(priceRows.first().basePrice?.tiers)
        assertNull(priceRows.last().basePrice)
        val board = (display(ranking) as AssistantDataComponent.BenchmarkRanking).board
        assertEquals(listOf(1, 1), board.rankings.map { it.rank })
        assertEquals("percent", board.unit)
        assertNull(discovery.dataRef)
        assertEquals(1, catalog.searches)
        assertEquals(1, catalog.detailReads)
        assertEquals(listOf(false), benchmarks.reconcileBenchmarks)
    }

    @Test fun combinesReferencesInRequestedOrderAndEnforcesTheTotalRowLimit() = runTest {
        val first = query("get_model_prices", ModelArgs)
        val otherCatalog = FakeToolCatalog().also {
            it.detail = it.detail.copy(id = "lab/other", name = "Other")
        }
        val other = catalogExecutor(otherCatalog).execute(
            LlmToolCall("other", "get_model_prices", """{"id":"lab/other","limit":1}"""), session,
        ) {} as ToolResult.Success
        val result = show("api_price_comparison", listOf(requireNotNull(other.dataRef), requireNotNull(first.dataRef)), 2)
            as ToolResult.Displayed
        assertTrue(result.truncated)
        assertEquals(2, result.rows)
        assertEquals(listOf("lab/other", "deepseek/v3"),
            (result.component as AssistantDataComponent.ApiPriceComparison).rows.map { it.modelId })
        assertFalse(result.toContent().contains("Provider"))
    }

    @Test fun rejectsUnknownTypesFabricatedDataMalformedReferencesAndMismatchedResults() = runTest {
        val ref = requireNotNull(query("search_models", "{}").dataRef)
        val detailRef = requireNotNull(query("get_model_detail", ModelArgs).dataRef)
        for (arguments in listOf(
            """{"component_type":"unknown","data_refs":["$ref"]}""",
            """{"component_type":"model_list","data_refs":["$ref"],"price":0}""",
            """{"component_type":"model_list","data_refs":["$ref"],"limit":11}""",
            """{"component_type":"model_list","data_refs":"$ref"}""",
            """{"component_type":"model_list","data_refs":[]}""",
            """{"component_type":"model_list","data_refs":["$ref","$ref"]}""",
            """{"component_type":"model_list","data_refs":["deepseek/v3"]}""",
            """{"component_type":"model_list","data_refs":[null]}""",
        )) {
            assertEquals(ToolResult.Failure(ToolError.INVALID_ARGUMENTS), executeShow(arguments))
        }
        assertEquals(ToolResult.Failure(ToolError.INVALID_ARGUMENTS), show("model_list", listOf(ref, detailRef)))
        assertEquals(ToolResult.Failure(ToolError.INCOMPATIBLE_DATA), show("benchmark_ranking", listOf(ref)))
        assertEquals(ToolResult.Failure(ToolError.INVALID_DATA_REFERENCE),
            show("model_list", listOf(FakeReference)))
        assertEquals(ToolResult.Failure(ToolError.INVALID_DATA_REFERENCE),
            executeShow("""{"component_type":"model_list","data_refs":["$ref"]}""", ToolSession()))
        repeat(MAX_COMPONENTS) { assertTrue(show("model_list", listOf(ref)) is ToolResult.Displayed) }
        assertEquals(ToolResult.Failure(ToolError.DISPLAY_LIMIT), show("model_list", listOf(ref)))
    }

    @Test fun emptyOversizedOrInvalidQueryResultsCannotBePresented() = runTest {
        assertNull(query("search_models", """{"query":"no-match"}""").dataRef)
        assertNull(query("get_benchmark_ranking", """{"benchmark":"coding-v2"}""").dataRef)
        assertNull(query("get_model_benchmarks", """{"id":"deepseek/v3","benchmark":"no-match"}""").dataRef)
        catalog.models = catalog.models.map { it.copy(id = "x".repeat(257)) }
        val newSession = ToolSession()
        val invalid = executor.execute(LlmToolCall("invalid", "search_models", "{}"), newSession) {} as ToolResult.Success
        assertNull(invalid.dataRef)

        catalog.models = listOf(catalog.models.first().copy(name = "大".repeat(6_000)))
        val oversized = executor.execute(LlmToolCall("oversized", "search_models", "{}")) {}
        assertEquals(ToolResult.Failure(ToolError.RESULT_TOO_LARGE), oversized)
    }

    private suspend fun query(name: String, arguments: String) =
        executor.execute(LlmToolCall(name, name, arguments), session) {} as ToolResult.Success

    private suspend fun display(result: ToolResult.Success): AssistantDataComponent = requireNotNull(result.displayData).let {
        (show(it.type.wireName, listOf(requireNotNull(result.dataRef))) as ToolResult.Displayed).component
    }

    private suspend fun show(type: String, refs: List<String>, limit: Int = MAX_COMPONENT_ROWS) = executeShow(buildJsonObject {
        put("component_type", type)
        put("data_refs", JsonArray(refs.map(::JsonPrimitive)))
        put("limit", limit)
    }.toString())

    private suspend fun executeShow(arguments: String, scope: ToolSession = session) =
        executor.execute(LlmToolCall("display", "show_data", arguments), scope) {}

    private companion object {
        const val ModelArgs = """{"id":"deepseek/v3"}"""
        const val FakeReference = "data_00000000-0000-0000-0000-000000000000"
    }
}
