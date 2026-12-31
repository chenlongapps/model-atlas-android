package io.github.chenlongapps.modelatlas.ai.tools

import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.tools.catalog.GetBenchmarkRankingTool
import io.github.chenlongapps.modelatlas.ai.tools.catalog.GetModelBenchmarksTool
import io.github.chenlongapps.modelatlas.ai.tools.catalog.GetModelDetailTool
import io.github.chenlongapps.modelatlas.ai.tools.catalog.GetModelPricesTool
import io.github.chenlongapps.modelatlas.ai.tools.catalog.SearchModelsTool
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelDetailOffering
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPriceTier
import io.github.chenlongapps.modelatlas.data.model.ModelDetailProvider
import io.github.chenlongapps.modelatlas.data.model.ModelParameters
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.repository.BenchmarkRepository
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CatalogToolsTest {
    private val catalog = FakeToolCatalog()
    private val benchmarks = FakeToolBenchmarks()
    private val executor = catalogExecutor(catalog, benchmarks)

    @Test fun searchMatchesDisplayNameButExactLabFilterUsesId() = runTest {
        catalog.models = listOf(ModelSummary("lab/m", "M", labDisplayName = "New Brand"))
        assertEquals(listOf("lab/m"), search("""{"query":"brand NEW","lab":"lab"}""").ids())
        assertTrue(search("""{"lab":"New Brand"}""").ids().isEmpty())
    }

    @Test fun combinesExactLabTokensWeightsAndRequiredMimeCategories() = runTest {
        val result = search("""
            {"query":"DeepSeek V3","lab":"DEEPSEEK","open_weights":true,"min_context":131072,"min_output":16384,
             "input_modalities":["text","image","audio"],"output_modalities":["text"]}
        """.trimIndent())
        assertEquals(listOf("deepseek/v3"), result.ids())
        val model = result.getValue("models").jsonArray.single().jsonObject
        assertEquals(listOf("text", "image", "audio"), model.getValue("input_modalities").jsonArray.map { it.jsonPrimitive.content })
        assertEquals(1, catalog.searches)
        assertEquals(0, catalog.detailReads)
    }

    @Test fun falseZeroEmptyAndMissingStayDistinctAndFilterCorrectly() = runTest {
        assertEquals(listOf("lab/zero"), search("""{"open_weights":false,"min_context":0,"min_output":0}""").ids())
        val zero = search("""{"query":"lab/zero"}""").getValue("models").jsonArray.single().jsonObject
        assertEquals(JsonPrimitive(false), zero["open_weights"])
        assertEquals(JsonPrimitive(0), zero["context_limit_tokens"])
        assertTrue(zero.getValue("input_modalities").jsonArray.isEmpty())
        val unknown = search("""{"query":"lab/unknown"}""").getValue("models").jsonArray.single().jsonObject
        for (field in listOf("open_weights", "context_limit_tokens", "output_limit_tokens", "input_modalities")) {
            assertEquals(JsonNull, unknown[field])
        }
        assertTrue(search("""{"query":"lab/unknown","min_output":0}""").ids().isEmpty())
        assertTrue(search("""{"query":"lab/zero","input_modalities":["text"]}""").ids().isEmpty())
    }

    @Test fun searchReturnsReleaseDatesAtTheirOriginalPrecision() = runTest {
        catalog.models = listOf(
            ModelSummary("lab/a", "A", releaseDate = "2026"),
            ModelSummary("lab/b", "B", releaseDate = "2026-04"),
            ModelSummary("lab/c", "C", releaseDate = "2026-04-15"),
            ModelSummary("lab/d", "D"),
        )
        val rows = search("{}").rows("models")
        assertEquals(listOf(JsonPrimitive("2026"), JsonPrimitive("2026-04"), JsonPrimitive("2026-04-15"), JsonNull),
            rows.map { it["release_date"] })
        assertEquals(0, catalog.detailReads)
    }

    @Test fun searchFiltersReleaseDatesByInclusiveAndOpenEndedRanges() = runTest {
        catalog.models = listOf(
            ModelSummary("lab/year", "A", releaseDate = "2024"),
            ModelSummary("lab/month", "B", releaseDate = "2024-02"),
            ModelSummary("lab/start", "C", releaseDate = "2024-02-01"),
            ModelSummary("lab/end", "D", releaseDate = "2024-02-29"),
            ModelSummary("lab/after", "E", releaseDate = "2024-03-01"),
            ModelSummary("lab/missing", "F"),
            ModelSummary("lab/invalid", "G", releaseDate = "2024-02-30"),
        )
        assertEquals(listOf("lab/month", "lab/start", "lab/end"),
            search("""{"release_date_from":"2024-02-01","release_date_to":"2024-02-29"}""").ids())
        assertEquals(listOf("lab/end"),
            search("""{"release_date_from":"2024-02-29","release_date_to":"2024-02-29"}""").ids())
        assertEquals(listOf("lab/end", "lab/after"), search("""{"release_date_from":"2024-02-29"}""").ids())
        assertEquals(listOf("lab/month", "lab/start", "lab/end"), search("""{"release_date_to":"2024-02-29"}""").ids())
        assertEquals(listOf("lab/year", "lab/month", "lab/start", "lab/end", "lab/after"),
            search("""{"release_date_from":"2024-01-01","release_date_to":"2024-12-31"}""").ids())
        val constrained = search("""{"query":"lab/end","release_date_from":"2024-02-29","limit":1}""")
        assertEquals(listOf("lab/end"), constrained.ids())
        assertEquals(JsonPrimitive(1), constrained["total_matches"])
        assertEquals(JsonPrimitive(false), constrained["truncated"])
        assertEquals(7, search("{}").ids().size)
    }

    @Test fun searchRejectsInvalidReleaseDateBoundsBeforeReadingCatalog() = runTest {
        for (arguments in listOf(
            """{"release_date_from":"2025-02-29"}""",
            """{"release_date_to":"2024-02"}""",
            """{"release_date_to":20240229}""",
            """{"release_date_from":null}""",
            """{"release_date_from":"2024-03-01","release_date_to":"2024-02-29"}""",
        )) {
            assertEquals(arguments, ToolResult.Failure(ToolError.INVALID_ARGUMENTS),
                executor.execute(LlmToolCall("bad-dates", "search_models", arguments)) {})
        }
        assertEquals(0, catalog.searches)
    }

    @Test fun limitReturnsDeterministicSubsetAndAccurateCountsIncludingEmpty() = runTest {
        catalog.models = (21 downTo 1).map { ModelSummary("lab/${it.toString().padStart(2, '0')}", "Same") }
        val default = search("{}")
        assertEquals(10, default.ids().size)
        assertEquals("lab/01", default.ids().first())
        assertEquals("lab/10", default.ids().last())
        assertEquals(JsonPrimitive(21), default["total_matches"])
        assertEquals(JsonPrimitive(10), default["returned_count"])
        assertEquals(JsonPrimitive(true), default["truncated"])
        assertEquals(20, search("""{"limit":20}""").ids().size)
        val empty = search("""{"query":"不存在"}""")
        assertEquals(JsonPrimitive(0), empty["total_matches"])
        assertEquals(JsonPrimitive(0), empty["returned_count"])
        assertEquals(JsonPrimitive(false), empty["truncated"])
        assertTrue(empty.ids().isEmpty())
    }

    @Test fun byteLimitedPagesUseWholeRowsAndReferencesMatchEachPage() = runTest {
        val models = (1..5).map { ModelSummary("lab/$it", "$it${"大".repeat(1_900)}") }
        catalog.models = models
        val session = ToolSession()
        suspend fun page(args: String, scope: ToolSession = session) =
            executor.execute(LlmToolCall("a", "search_models", args), scope) {}

        val first = page("""{"lab":"lab","limit":20}""") as ToolResult.Success
        val cursor = first.data.jsonObject.getValue("next_cursor").jsonPrimitive.content
        assertEquals(2, first.count)
        assertTrue(first.toContent().encodeToByteArray().size <= MAX_TOOL_RESULT_BYTES)
        assertEquals(listOf("lab/1", "lab/2"), first.data.jsonObject.ids())
        val continuation = """{"lab":"lab","cursor":"$cursor","limit":2}"""
        assertEquals(ToolResult.Failure(ToolError.INVALID_CURSOR), page(continuation, ToolSession()))
        assertEquals(ToolResult.Failure(ToolError.INVALID_CURSOR), page("""{"lab":"other","cursor":"$cursor"}"""))
        assertEquals(ToolResult.Failure(ToolError.INVALID_CURSOR),
            executor.execute(LlmToolCall("b", "get_benchmark_ranking", """{"cursor":"$cursor"}"""), session) {})

        catalog.models = emptyList()
        val second = page(continuation) as ToolResult.Success
        val secondData = second.data.jsonObject
        assertEquals(listOf("lab/3", "lab/4"), secondData.ids())
        val show = """{"component_type":"model_list","data_refs":["${second.dataRef}"]}"""
        val displayed = executor.execute(LlmToolCall("show", "show_data", show), session) {} as ToolResult.Displayed
        assertEquals(secondData.ids(), (displayed.component as AssistantDataComponent.ModelList).models.map { it.id })
        val next = secondData.getValue("next_cursor").jsonPrimitive.content
        val last = page("""{"lab":"lab","cursor":"$next"}""") as ToolResult.Success
        assertEquals(listOf("lab/5"), last.data.jsonObject.ids())
        assertEquals(JsonPrimitive(5), last.data.jsonObject["total_matches"])
        assertFalse(last.truncated)
        assertFalse("next_cursor" in last.data.jsonObject)
        assertEquals(1, catalog.searches)
    }

    @Test fun everyCatalogListCanContinueFromItsFirstPage() = runTest {
        catalog.detail = catalog.detail.copy(benchmarks = catalog.detail.benchmarks.orEmpty() +
            ModelBenchmark("Other Eval", 1.0, benchmarkId = "other"))
        val session = ToolSession()
        for ((tool, filters, field, id, expected) in listOf(
            PageCase("get_benchmark_ranking", "\"category\":\"coding\"", "benchmarks", "benchmark_id", "coding-v2"),
            PageCase("get_benchmark_ranking", "\"benchmark\":\"coding-v1\"", "rankings", "model_id", "deepseek/r1"),
            PageCase("get_model_benchmarks", "\"id\":\"deepseek/v3\"", "benchmarks", "benchmark_id", "other"),
            PageCase("get_model_prices", "\"id\":\"deepseek/v3\"", "offerings", "offering_id", "unpriced"),
        )) {
            suspend fun call(args: String) =
                (executor.execute(LlmToolCall(tool, tool, args), session) {} as ToolResult.Success).data.jsonObject
            val first = call("""{$filters,"limit":1}""")
            val cursor = first.getValue("next_cursor").jsonPrimitive.content
            val second = call("""{$filters,"limit":1,"cursor":"$cursor"}""")
            assertEquals(JsonPrimitive(expected), second.rows(field).single()[id])
        }
        assertEquals(1, catalog.detailReads)
        assertEquals(listOf(false), benchmarks.reconcileBenchmarks)
    }

    @Test fun detailReturnsTechnicalFieldsAndReadsWithBenchmarkReconciliationDisabled() = runTest {
        val result = executor.execute(LlmToolCall("a", "get_model_detail", """{"id":"deepseek/v3"}""")) {}
            as ToolResult.Success
        val data = result.data.jsonObject
        assertEquals(JsonPrimitive("deepseek/v3"), data["id"])
        assertEquals(JsonPrimitive(1_700_000_000_000L), data["fetched_at_epoch_millis"])
        assertEquals(JsonPrimitive("2024-12"), data["knowledge_cutoff"])
        assertEquals(JsonPrimitive("2024-12-26"), data["release_date"])
        assertEquals(JsonPrimitive("MIT"), data["license"])
        assertEquals(JsonPrimitive(131_072), data["context_limit_tokens"])
        assertEquals(JsonPrimitive(65_536), data["input_limit_tokens"])
        assertEquals(JsonPrimitive(16_384), data["output_limit_tokens"])
        assertEquals(JsonPrimitive(false), data.getValue("capabilities").jsonObject["reasoning"])
        assertEquals(JsonNull, data.getValue("capabilities").jsonObject["tool_call"])
        assertEquals(JsonPrimitive("671.25"), data.getValue("parameters").jsonObject["total_billion"])
        assertEquals(JsonNull, data.getValue("parameters").jsonObject["active_billion"])
        assertFalse("providers" in data)
        assertFalse("benchmarks" in data)
        assertEquals(listOf(false), catalog.reconcileBenchmarks)
        assertEquals(ToolResult.Failure(ToolError.NOT_FOUND),
            executor.execute(LlmToolCall("b", "get_model_detail", """{"id":"missing"}""")) {})
    }

    @Test fun rejectsUnknownToolsAndInvalidInputsBeforeReadingAndSummarizesAllowedArguments() = runTest {
        val invocations = mutableListOf<ToolInvocation>()
        val unknown = executor.execute(LlmToolCall("secret-id", "secret-tool", "{}")) { invocations += it }
        assertEquals(ToolResult.Failure(ToolError.UNKNOWN_TOOL), unknown)
        assertEquals(ToolInvocation(null), invocations.single())
        for (raw in listOf(
            "{", "null", "[]", """{"limit":"2"}""", """{"limit":0}""", """{"limit":21}""", """{"limit":1.0}""",
            """{"open_weights":"false"}""", """{"open_weights":null}""", """{"min_context":-1}""",
            """{"min_output":9223372036854775808}""", """{"input_modalities":["text","text"]}""",
            """{"input_modalities":["HTML"]}""", """{"query":" "}""", """{"query":33}""", """{"extra":true}""",
            " ".repeat(4_097) + "{}",
        )) {
            assertEquals(raw.take(80), ToolResult.Failure(ToolError.INVALID_ARGUMENTS),
                executor.execute(LlmToolCall("x", "search_models", raw)) { invocations += it })
        }
        assertEquals(ToolResult.Failure(ToolError.INVALID_ARGUMENTS),
            executor.execute(LlmToolCall("x", "get_model_detail", "{}")) { invocations += it })
        assertEquals(0, catalog.searches)
        assertEquals(0, catalog.detailReads)
        executor.execute(LlmToolCall("search", "search_models", """{"query":"Model A","min_context":1024}""")) { invocations += it }
        assertEquals(ToolInvocation("search_models", listOf(ToolArgumentSummary("query", "Model A"), ToolArgumentSummary("min_context", "1024"))),
            invocations.last())
    }

    @Test fun mapsQueryFailureTimeoutAndOversizedResultsToStructuredErrors() = runTest {
        catalog.search = { error("private data") }
        val failure = executor.execute(LlmToolCall("a", "search_models", "{}")) {}
        assertEquals(ToolResult.Failure(ToolError.QUERY_FAILED), failure)
        assertFalse(failure.toContent().contains("private data"))
        catalog.search = { awaitCancellation() }
        assertEquals(ToolResult.Failure(ToolError.TIMEOUT), executor.execute(LlmToolCall("b", "search_models", "{}")) {})
        catalog.search = { listOf(ModelSummary("lab/model", "模型".repeat(10_000))) }
        assertEquals(ToolResult.Failure(ToolError.RESULT_TOO_LARGE), executor.execute(LlmToolCall("c", "search_models", "{}")) {})
    }

    @Test fun modelScoresKeepUnmappedRecordsTextScoresAndSeparateRuns() = runTest {
        val runs = listOf(
            ModelBenchmark("Coding Eval", 0.0, benchmarkId = "coding-v1", toolsEnabled = false, version = "1"),
            ModelBenchmark("Separate Eval", null, scoreText = "899 ± 18", benchmarkId = "unmapped:test"),
            ModelBenchmark("Coding Eval", 1.0, benchmarkId = "coding-v1", variant = "with tools"),
        )
        catalog.detail = catalog.detail.copy(benchmarks = runs)
        val scores = query("get_model_benchmarks", """{"id":"deepseek/v3"}""").rows("benchmarks")
        assertEquals(JsonPrimitive(0.0), scores[0]["score"])
        assertEquals(JsonPrimitive(false), scores[0]["tools_enabled"])
        assertEquals(JsonNull, scores[1]["score"])
        assertEquals(JsonPrimitive("899 ± 18"), scores[1]["score_text"])
        assertEquals(JsonPrimitive("unmapped:test"), scores[1]["benchmark_id"])
        assertEquals(JsonPrimitive("with tools"), scores[2]["variant"])
        val filtered = query("get_model_benchmarks", """{"id":"deepseek/v3","benchmark":"coding-v1","limit":1}""")
        assertEquals(JsonPrimitive(2), filtered["total_matches"])
        assertEquals(JsonPrimitive(1), filtered["returned_count"])
        assertEquals(JsonPrimitive(true), filtered["truncated"])
        for (stored in listOf(null, emptyList<ModelBenchmark>())) {
            catalog.detail = catalog.detail.copy(benchmarks = stored)
            val result = query("get_model_benchmarks", """{"id":"deepseek/v3"}""")
            assertEquals(JsonPrimitive(0), result["total_matches"])
            if (stored == null) assertEquals(JsonNull, result["benchmarks"])
            else assertTrue(result.rows("benchmarks").isEmpty())
        }
        assertTrue(catalog.reconcileBenchmarks.all { !it })
    }

    @Test fun rankingDiscoversCategoriesAndDisambiguatesNamesBeforeReturningExistingRanks() = runTest {
        val discovery = query("get_benchmark_ranking", """{"category":"CODING","limit":1}""")
        assertEquals(JsonPrimitive(2), discovery["total_matches"])
        assertEquals(JsonPrimitive(true), discovery["truncated"])
        val ambiguous = query("get_benchmark_ranking", """{"benchmark":"coding eval"}""").rows("benchmarks")
        assertEquals(listOf("coding-v1", "coding-v2"), ambiguous.map { it["benchmark_id"]!!.jsonPrimitive.content })
        val ranked = query("get_benchmark_ranking", """{"benchmark":"coding-v1","limit":2}""")
        assertEquals(JsonPrimitive(3), ranked["total_matches"])
        assertEquals(JsonPrimitive(true), ranked["truncated"])
        val rankings = ranked.rows("rankings")
        assertEquals(listOf(JsonPrimitive(1), JsonPrimitive(1)), rankings.map { it["rank"] })
        assertEquals(JsonPrimitive(91.123456), rankings[0]["score"])
        assertEquals(JsonPrimitive("1-beta"), rankings[0]["version"])
        assertEquals(JsonPrimitive("https://example.org/score"), rankings[0]["source"])
        assertTrue(query("get_benchmark_ranking", """{"benchmark":"missing"}""").rows("benchmarks").isEmpty())
        assertTrue(query("get_benchmark_ranking", """{"benchmark":"coding-v2"}""").rows("rankings").isEmpty())
        assertTrue(benchmarks.reconcileBenchmarks.isNotEmpty())
        assertTrue(benchmarks.reconcileBenchmarks.all { !it })
    }

    @Test fun pricesKeepOfferingsSeparateWithZeroMissingTiersAndModes() = runTest {
        val data = query("get_model_prices", """{"id":"deepseek/v3"}""")
        assertEquals(JsonPrimitive("USD"), data["currency"])
        assertEquals(JsonPrimitive(1_000_000), data["per_tokens"])
        val offerings = data.rows("offerings")
        assertEquals(JsonPrimitive("provider"), offerings[0]["provider_id"])
        val price = offerings[0].getValue("price").jsonObject
        assertEquals(JsonPrimitive(0.0), price["input"])
        assertEquals(JsonNull, price["cache_read"])
        val tier = price.rows("tiers").single()
        assertEquals(JsonPrimitive("context"), tier["type"])
        assertEquals(JsonPrimitive(262_144), tier["size"])
        assertEquals(JsonPrimitive(2.7), tier.getValue("price").jsonObject["output"])
        val modes = offerings[0].getValue("modes").jsonObject
        assertEquals(JsonPrimitive(3.1), modes.getValue("thinking").jsonObject["reasoning"])
        assertEquals(JsonNull, modes["unpriced"])
        assertEquals(JsonNull, offerings[1]["price"])
        val filtered = query("get_model_prices", """{"id":"deepseek/v3","provider_id":"provider","limit":1}""")
        assertEquals(JsonPrimitive(true), filtered["truncated"])
        assertEquals(1, filtered.rows("offerings").size)
        assertTrue(query("get_model_prices", """{"id":"deepseek/v3","provider_id":"missing"}""").rows("offerings").isEmpty())
        assertTrue(catalog.reconcileBenchmarks.all { !it })
    }

    @Test fun newToolsRejectInvalidArgumentsBeforeReadingAndReportMissingModels() = runTest {
        for ((name, arguments) in listOf(
            "get_model_benchmarks" to "{}",
            "get_model_benchmarks" to """{"id":"deepseek/v3","benchmark":" "}""",
            "get_benchmark_ranking" to """{"category":42}""",
            "get_benchmark_ranking" to """{"limit":21}""",
            "get_model_prices" to """{"id":"deepseek/v3","provider_id":null}""",
        )) {
            assertEquals(ToolResult.Failure(ToolError.INVALID_ARGUMENTS),
                executor.execute(LlmToolCall("x", name, arguments)) {})
        }
        assertEquals(0, catalog.detailReads)
        assertTrue(benchmarks.reconcileBenchmarks.isEmpty())
        for (name in listOf("get_model_prices", "get_model_benchmarks")) {
            assertEquals(ToolResult.Failure(ToolError.NOT_FOUND),
                executor.execute(LlmToolCall("x", name, """{"id":"missing"}""")) {})
        }
    }

    private suspend fun search(args: String) = (executor.execute(LlmToolCall("a", "search_models", args)) {} as ToolResult.Success).data.jsonObject
    private suspend fun query(name: String, args: String) =
        (executor.execute(LlmToolCall("a", name, args)) {} as ToolResult.Success).data.jsonObject
    private fun JsonObject.rows(field: String) = getValue(field).jsonArray.map { it.jsonObject }
    private fun JsonObject.ids() =
        getValue("models").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }

    private data class PageCase(val tool: String, val filters: String, val field: String, val id: String, val second: String)
}

internal fun catalogExecutor(catalog: ModelRepository, benchmarks: BenchmarkRepository = FakeToolBenchmarks()) =
    ToolExecutor(ToolRegistry(setOf(
        SearchModelsTool(catalog), GetModelDetailTool(catalog), GetModelBenchmarksTool(catalog),
        GetBenchmarkRankingTool(benchmarks), GetModelPricesTool(catalog), ShowDataTool(),
    )), Dispatchers.Unconfined)

internal class FakeToolBenchmarks : BenchmarkRepository {
    val reconcileBenchmarks = mutableListOf<Boolean>()
    private val first = BenchmarkBoard(
        "board-1", "coding-v1", "Coding Eval", "1", "accuracy", "percent", "coding", "Code tasks",
        true, 0.0, 100.0, rankings = listOf(
            BenchmarkBoardEntry("a", "deepseek/v3", "DeepSeek V3", "deepseek", 91.123456, null, rank = 1,
                variant = "no tools", version = "1-beta", source = "https://example.org/score"),
            BenchmarkBoardEntry("b", "deepseek/r1", "DeepSeek R1", "deepseek", 91.123456, null, rank = 1),
            BenchmarkBoardEntry("c", "lab/zero", "Zero", "lab", 0.0, null, rank = 3),
        ),
    )

    override fun observeBoards(reconcileBenchmarks: Boolean) = flowOf(listOf(
        first,
        first.copy(id = "board-2", benchmarkId = "coding-v2", version = "2", rankings = emptyList()),
        first.copy(id = "board-3", benchmarkId = "science", name = "Science Eval", category = "science", rankings = emptyList()),
    )).also { this.reconcileBenchmarks += reconcileBenchmarks }
}

internal class FakeToolCatalog : ModelRepository {
    var models = listOf(
        ModelSummary("deepseek/v3", "DeepSeek V3", openWeights = true, contextLimitTokens = 131_072,
            outputLimitTokens = 16_384, inputModalities = listOf("text/plain", "image/png", "image/jpeg", "audio/wav"),
            outputModalities = listOf("text"), releaseDate = "2024-12-26"),
        ModelSummary("deepseek/r1", "DeepSeek R1", openWeights = true, contextLimitTokens = 131_072,
            outputLimitTokens = 8_192, inputModalities = listOf("text", "image")),
        ModelSummary("lab/unknown", "Unknown"),
        ModelSummary("lab/zero", "Zero", openWeights = false, contextLimitTokens = 0, outputLimitTokens = 0,
            inputModalities = emptyList()),
    )
    var search: suspend () -> List<ModelSummary> = { models }
    var beforeDetailRead: suspend () -> Unit = {}
    var searches = 0
    var detailReads = 0
    val reconcileBenchmarks = mutableListOf<Boolean>()

    override fun observeModels() = flow {
        searches++
        emit(search())
    }

    var detail = ModelDetail(
            "deepseek/v3", "DeepSeek V3", license = "MIT", fetchedAtEpochMillis = 1_700_000_000_000L, source = "atlas",
            metadata = ModelDetailMetadata(contextLimitTokens = 131_072, inputLimitTokens = 65_536, outputLimitTokens = 16_384,
                releaseDate = "2024-12-26", knowledgeCutoff = "2024-12", reasoning = false, openWeights = true),
            parameters = ModelParameters(BigDecimal("671.25")),
            providers = listOf(ModelDetailProvider("provider", "Provider", null, listOf(
                ModelDetailOffering("priced", "Priced", ModelDetailMetadata(), null,
                    ModelDetailPrice(input = 0.0, output = 1.2,
                        tiers = listOf(ModelDetailPriceTier("context", 262_144, ModelDetailPrice(output = 2.7)))),
                    modes = mapOf("thinking" to ModelDetailPrice(reasoning = 3.1), "unpriced" to null),
                    reasoningOptions = null, interleaved = null, source = "models.dev", fetchedAtEpochMillis = 1L),
                ModelDetailOffering("unpriced", "Unpriced", ModelDetailMetadata(), null, null, null,
                    null, null, "models.dev", 1L),
            ))),
            benchmarks = listOf(ModelBenchmark("Coding Eval", 91.123456, benchmarkId = "coding-v1")),
    )

    override fun observeModelDetail(id: String, reconcileBenchmarks: Boolean) = flow {
        detailReads++
        this@FakeToolCatalog.reconcileBenchmarks += reconcileBenchmarks
        beforeDetailRead()
        emit(detail.takeIf { it.id == id })
    }

    override suspend fun hasLocalCatalog(): Boolean = error("Tools must not initialize the catalog")
    override suspend fun refresh(): Boolean = error("Tools must not refresh the catalog")
}
