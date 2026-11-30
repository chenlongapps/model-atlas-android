package io.github.chenlongapps.modelatlas.ai.tools

import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.tools.catalog.GetModelDetailTool
import io.github.chenlongapps.modelatlas.ai.tools.catalog.SearchModelsTool
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelDetailProvider
import io.github.chenlongapps.modelatlas.data.model.ModelParameters
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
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
    private val executor = catalogExecutor(catalog)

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

    @Test fun rejectsUnknownToolsAndInvalidInputsBeforeReadingAndKeepsFreeTextOutOfUi() = runTest {
        val invocations = mutableListOf<ToolInvocation>()
        val unknown = executor.execute(LlmToolCall("secret-id", "secret-tool", "{}"), { invocations += it })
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
                executor.execute(LlmToolCall("x", "search_models", raw), { invocations += it }))
        }
        assertEquals(ToolResult.Failure(ToolError.INVALID_ARGUMENTS),
            executor.execute(LlmToolCall("x", "get_model_detail", "{}"), { invocations += it }))
        assertEquals(0, catalog.searches)
        assertEquals(0, catalog.detailReads)
        executor.execute(LlmToolCall("secret-id", "search_models", """{"query":"secret","min_context":1024}"""), { invocations += it })
        assertEquals(ToolInvocation("search_models", listOf(ToolArgumentSummary("query", null), ToolArgumentSummary("min_context", "1024"))),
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

    private suspend fun search(args: String) = (executor.execute(LlmToolCall("a", "search_models", args)) {} as ToolResult.Success).data.jsonObject
    private fun JsonObject.ids() =
        getValue("models").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }
}

internal fun catalogExecutor(catalog: ModelRepository) =
    ToolExecutor(ToolRegistry(setOf(SearchModelsTool(catalog), GetModelDetailTool(catalog))), Dispatchers.Unconfined)

internal class FakeToolCatalog : ModelRepository {
    var models = listOf(
        ModelSummary("deepseek/v3", "DeepSeek V3", openWeights = true, contextLimitTokens = 131_072,
            outputLimitTokens = 16_384, inputModalities = listOf("text/plain", "image/png", "image/jpeg", "audio/wav"),
            outputModalities = listOf("text")),
        ModelSummary("deepseek/r1", "DeepSeek R1", openWeights = true, contextLimitTokens = 131_072,
            outputLimitTokens = 8_192, inputModalities = listOf("text", "image")),
        ModelSummary("lab/unknown", "Unknown"),
        ModelSummary("lab/zero", "Zero", openWeights = false, contextLimitTokens = 0, outputLimitTokens = 0,
            inputModalities = emptyList()),
    )
    var search: suspend () -> List<ModelSummary> = { models }
    var searches = 0
    var detailReads = 0
    val reconcileBenchmarks = mutableListOf<Boolean>()

    override fun observeModels() = flow {
        searches++
        emit(search())
    }

    override fun observeModelDetail(id: String, reconcileBenchmarks: Boolean) = flowOf(
        if (id != "deepseek/v3") null else ModelDetail(
            id, "DeepSeek V3", license = "MIT", fetchedAtEpochMillis = 1_700_000_000_000L, source = "atlas",
            metadata = ModelDetailMetadata(contextLimitTokens = 131_072, inputLimitTokens = 65_536, outputLimitTokens = 16_384,
                releaseDate = "2024-12-26", knowledgeCutoff = "2024-12", reasoning = false, openWeights = true),
            parameters = ModelParameters(BigDecimal("671.25")),
            providers = listOf(ModelDetailProvider("p", "provider", null, emptyList())),
            benchmarks = listOf(ModelBenchmark("benchmark", 100.0)),
        ),
    ).also {
        detailReads++
        this.reconcileBenchmarks += reconcileBenchmarks
    }

    override suspend fun hasLocalCatalog(): Boolean = error("Tools must not initialize the catalog")
    override suspend fun refresh(): Boolean = error("Tools must not refresh the catalog")
}
