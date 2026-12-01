package io.github.chenlongapps.modelatlas.ai.orchestration

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmResponseContext
import io.github.chenlongapps.modelatlas.ai.history.decodeExchange
import io.github.chenlongapps.modelatlas.ai.history.encodeExchange
import io.github.chenlongapps.modelatlas.ai.transport.responseScope
import io.github.chenlongapps.modelatlas.ai.LlmUsage
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.openai.OpenAiCompatibleClient
import io.github.chenlongapps.modelatlas.ai.tools.AssistantComponentType
import io.github.chenlongapps.modelatlas.ai.tools.FakeToolCatalog
import io.github.chenlongapps.modelatlas.ai.tools.ReadOnlyTool
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolExecutor
import io.github.chenlongapps.modelatlas.ai.tools.ToolParameter
import io.github.chenlongapps.modelatlas.ai.tools.ToolRegistry
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import io.github.chenlongapps.modelatlas.ai.tools.ToolSession
import io.github.chenlongapps.modelatlas.ai.tools.catalogExecutor
import io.github.chenlongapps.modelatlas.ai.transport.LlmTransport
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import java.time.Clock
import java.time.Instant
import java.time.InstantSource
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.Dispatcher
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class ChatOrchestratorTest {
    private val catalog = FakeToolCatalog()
    private val config = LlmConfig("https://example.test/v1", "fake", "mock-model")
    private val clock = Clock.fixed(Instant.parse("2026-10-19T00:00:00Z"), ZoneOffset.UTC)

    @Test fun catalogQuestionsRoundTripThroughMockServerAndPreserveToolHistory() = runBlocking {
        val scenarios = listOf(
            Scenario("有哪些开放权重模型？", listOf(search("""{"open_weights":true}""")), listOf("deepseek/r1", "deepseek/v3")),
            Scenario("有哪些支持图片输入、上下文至少为 128K 的模型？",
                listOf(search("""{"input_modalities":["image"],"min_context":131072}""")), listOf("deepseek/r1", "deepseek/v3")),
            Scenario("帮我查询 DeepSeek 的模型。", listOf(search("""{"lab":"deepseek"}""")), listOf("deepseek/r1", "deepseek/v3")),
            Scenario("介绍一下 DeepSeek V3 的技术参数。", listOf(
                search("""{"query":"DeepSeek V3"}""", id = "search-v3"),
                LlmToolCall("detail-v3", "get_model_detail", """{"id":"deepseek/v3"}"""),
            ), listOf("deepseek/v3", "deepseek/v3")),
            Scenario("有没有同时支持文本、图片和音频输入的模型？",
                listOf(search("""{"input_modalities":["text","image","audio"]}""")), listOf("deepseek/v3")),
            Scenario("2024 年 12 月发布了哪些模型？",
                listOf(search("""{"release_date_from":"2024-12-01","release_date_to":"2024-12-31"}""")),
                listOf("deepseek/v3")),
        )
        MockWebServer().use { server ->
            server.start()
            val config = LlmConfig(server.url("/v1/").toString(), "fake", "mock-model")
            val client = OpenAiCompatibleClient(LlmTransport(OkHttpClient(), Dispatchers.IO))
            val orchestrator = createOrchestrator(client)
            val history = mutableListOf<ChatExchange>()
            for ((index, scenario) in scenarios.withIndex()) {
                server.enqueue(sse(toolEvent(scenario.calls), finish("tool_calls")))
                server.enqueue(sse(textEvent("根据本地目录"), textEvent("回答 ${index + 1}"), finish("stop")))
                val events = mutableListOf<ChatEvent>()
                val turn = orchestrator.generate(config, history, scenario.question, true) { events += it }
                assertEquals("根据本地目录回答 ${index + 1}", events.filterIsInstance<ChatEvent.TextDelta>().joinToString("") { it.text })
                assertEquals("stop", turn.finishReason)
                assertEquals(scenario.calls.map { it.name }, events.filterIsInstance<ChatEvent.ToolStarted>().map { it.invocation.name })
                assertEquals(scenario.calls.size, events.filterIsInstance<ChatEvent.ToolFinished>().size)

                val first = server.body()
                val follow = server.body()
                val previous = first.messages()
                assertEquals("system", previous.first().string("role"))
                assertTrue(previous.first().string("content").contains("local catalog"))
                assertEquals(scenario.question, previous.last().string("content"))
                assertEquals(first["tools"], follow["tools"])
                val functions = first.getValue("tools").jsonArray.map { it.jsonObject.getValue("function").jsonObject }
                assertEquals(listOf("get_benchmark_ranking", "get_model_benchmarks", "get_model_detail",
                    "get_model_prices", "search_models", "show_data"), functions.map { it.string("name") })
                val searchProperties = functions.single { it.string("name") == "search_models" }
                    .getValue("parameters").jsonObject.getValue("properties").jsonObject
                assertEquals("string", searchProperties.getValue("release_date_from").jsonObject.string("type"))
                assertEquals("string", searchProperties.getValue("release_date_to").jsonObject.string("type"))
                assertEquals(history.flatMap { it.messages }.map { it.role.name.lowercase() },
                    previous.drop(1).dropLast(1).map { it.string("role") })
                assertEquals(history.flatMap { it.messages }.filter { it.role == LlmRole.TOOL }.map { it.toolCallId },
                    previous.filter { it.string("role") == "tool" }.map { it.string("tool_call_id") })

                val appended = follow.messages().drop(previous.size)
                val assistant = appended.first()
                assertEquals("assistant", assistant.string("role"))
                val calls = assistant.getValue("tool_calls").jsonArray
                assertEquals(scenario.calls.map { it.arguments },
                    calls.map { it.jsonObject.getValue("function").jsonObject.string("arguments") })
                val results = appended.drop(1)
                assertEquals(scenario.calls.map { it.id }, results.map { it.string("tool_call_id") })
                assertEquals(scenario.expectedIds, results.flatMap { message ->
                    val data = Json.parseToJsonElement(message.string("content")).jsonObject.getValue("data").jsonObject
                    data["models"]?.jsonArray?.map { it.jsonObject.string("id") } ?: listOf(data.string("id"))
                })
                history += turn.exchange
            }
            assertEquals(scenarios.size * 2, server.requestCount)
            assertEquals(scenarios.size, catalog.searches)
            assertEquals(1, catalog.detailReads)
        }
    }

    @Test fun recommendationRoundTripsCategoryRankingScoresAndPrices() = runBlocking {
        val discovery = LlmToolCall("discover", "get_benchmark_ranking", """{"category":"coding"}""")
        val ranking = LlmToolCall("rank", "get_benchmark_ranking", """{"benchmark":"coding-v1","limit":1}""")
        val scores = LlmToolCall("scores", "get_model_benchmarks", """{"id":"deepseek/v3","benchmark":"coding-v1"}""")
        val prices = LlmToolCall("prices", "get_model_prices", """{"id":"deepseek/v3"}""")
        val batches = listOf(listOf(discovery), listOf(ranking), listOf(scores, prices))
        val reply = "DeepSeek V3 在该编程评测并列第一，目录有服务商报价。"
        MockWebServer().use { server ->
            server.start()
            for (calls in batches) server.enqueue(sse(toolEvent(calls), finish("tool_calls")))
            server.enqueue(sse(textEvent(reply), finish("stop")))
            val config = LlmConfig(server.url("/v1/").toString(), "fake", "mock-model")
            val orchestrator = createOrchestrator(OpenAiCompatibleClient(LlmTransport(OkHttpClient(), Dispatchers.IO)))
            val turn = orchestrator.generate(config, emptyList(), "推荐适合编程且价格合适的模型", true) {}

            assertEquals(reply, turn.exchange.messages.last().content)
            val first = server.body()
            assertEquals(6, first.getValue("tools").jsonArray.size)
            val resultFields = listOf(listOf("benchmarks"), listOf("rankings"), listOf("benchmarks", "offerings"))
            for ((calls, fields) in batches.zip(resultFields)) {
                val follow = server.body()
                assertEquals(first["tools"], follow["tools"])
                val results = follow.messages().takeLast(calls.size)
                assertEquals(calls.map { it.id }, results.map { it.string("tool_call_id") })
                assertTrue(results.all { it.string("role") == "tool" })
                for ((message, field) in results.zip(fields)) {
                    val content = Json.parseToJsonElement(message.string("content")).jsonObject
                    assertEquals(JsonPrimitive(true), content["ok"])
                    val rows = content.getValue("data").jsonObject.getValue(field).jsonArray
                    val firstRow = rows.first().jsonObject
                    when (field) {
                        "benchmarks" -> assertEquals("coding-v1", firstRow.string("benchmark_id"))
                        "rankings" -> assertEquals("deepseek/v3", firstRow.string("model_id"))
                        "offerings" -> assertEquals("provider", firstRow.string("provider_id"))
                    }
                }
            }
            assertEquals(4, server.requestCount)
            assertEquals(listOf(false), catalog.reconcileBenchmarks)
        }
    }

    @Test fun sseDisplaysComponentsInCallOrderBetweenTextAndSendsOnlyAcknowledgementsBack() = runBlocking {
        val detail = LlmToolCall("detail", "get_model_detail", """{"id":"deepseek/v3"}""")
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val messages = request.bodyJson().messages()
                    return when (messages.last()["tool_call_id"]) {
                        null -> sse(toolEvent(listOf(search("""{"limit":1}"""), detail)), finish("tool_calls"))
                        JsonPrimitive("detail") -> {
                            val data = messages.takeLast(2).reversed().map { tool ->
                                Json.parseToJsonElement(tool.string("content")).jsonObject
                            }
                            val calls = data.mapIndexed { index, result ->
                                LlmToolCall("show-$index", "show_data", buildJsonObject {
                                    put("component_type", result.string("component_type"))
                                    putJsonArray("data_refs") { add(result.string("data_ref")) }
                                }.toString())
                            }
                            sse(textEvent("先看详情，再看列表。"), toolEvent(calls), finish("tool_calls"))
                        }
                        JsonPrimitive("show-1") -> sse(textEvent("以上是目录快照。"), finish("stop"))
                        else -> MockResponse(code = 500)
                    }
                }
            }
            server.start()
            val config = LlmConfig(server.url("/v1/").toString(), "fake", "mock-model")
            val orchestrator = createOrchestrator(OpenAiCompatibleClient(LlmTransport(OkHttpClient(), Dispatchers.IO)))
            val events = mutableListOf<ChatEvent>()
            orchestrator.generate(config, emptyList(), "列出模型并显示详情", true) { events += it }
            val answer = events.mapNotNull {
                when (it) {
                    is ChatEvent.TextDelta -> it.text
                    is ChatEvent.DataComponent -> it.component.type.wireName
                    else -> null
                }
            }
            assertEquals(listOf("先看详情，再看列表。", AssistantComponentType.MODEL_DETAIL.wireName,
                AssistantComponentType.MODEL_LIST.wireName, "以上是目录快照。"), answer)
            val displayCalls = events.filterIsInstance<ChatEvent.ToolStarted>().filterNot { it.visible }
            assertEquals(listOf("show-0", "show-1"), displayCalls.map { it.call.id })
            assertTrue(displayCalls.all { it.call.name == "show_data" && "data_refs" in it.call.arguments })
            assertEquals(displayCalls.map { it.callId }, events.filterIsInstance<ChatEvent.ToolFinished>()
                .filter { it.result is ToolResult.Displayed }.map { it.callId })
            assertEquals(3, server.requestCount)
            repeat(2) { server.takeRequest() }
            val acknowledgements = server.body().messages().takeLast(2)
            assertEquals(listOf("show-0", "show-1"), acknowledgements.map { it.string("tool_call_id") })
            acknowledgements.forEach {
                assertEquals("""{"ok":true,"data":{"displayed_rows":1,"truncated":false}}""", it.string("content"))
            }
            assertEquals(1, catalog.searches)
            assertEquals(1, catalog.detailReads)
        }
    }

    @Test fun reportsInvalidArgumentsAndUnknownToolsWithMatchingIdsWithoutExecutingThem() = runTest {
        val client = ScriptedClient { attempt, _ ->
            if (attempt == 1) emitCalls(listOf(search("{", "invalid"), LlmToolCall("unknown", "unregistered", "{}")))
            else emit(LlmChunk("answer", "stop"))
        }
        val events = mutableListOf<ChatEvent>()
        createOrchestrator(client).generate(config, emptyList(), "question", true) { events += it }
        assertEquals(0, catalog.searches)
        val results = client.requests.last().messages.filter { it.role == LlmRole.TOOL }
        assertEquals(listOf("invalid", "unknown"), results.map { it.toolCallId })
        assertEquals(listOf(ToolError.INVALID_ARGUMENTS, ToolError.UNKNOWN_TOOL),
            events.filterIsInstance<ChatEvent.ToolFinished>().map { (it.result as ToolResult.Failure).error })
    }

    @Test fun answersWhenTheRoundOrExecutionBudgetIsReached() = runTest {
        val executed = mutableListOf<ChatEvent>()
        val client = ScriptedClient { attempt, request ->
            if (request.tools.isEmpty()) emit(LlmChunk("answer", "stop"))
            else emitCalls(listOf(search(id = "call-$attempt")))
        }
        val orchestrator = createOrchestrator(client)
        val completed = orchestrator.generate(config, emptyList(), "q", true) { executed += it }
        assertEquals("answer", completed.exchange.messages.last().content)
        assertEquals(17, client.requests.size)
        assertEquals(16, executed.filterIsInstance<ChatEvent.ToolFinished>().size)
        assertEquals(1, catalog.searches)
        assertTrue(client.requests.last().tools.isEmpty())
        assertTrue(client.requests.last().messages.first().content!!.contains("Tool use has ended"))

        executed.clear()
        val many = ScriptedClient { attempt, request ->
            if (request.tools.isEmpty()) emit(LlmChunk("partial evidence", "stop"))
            else emitCalls(List(if (attempt == 1) 40 else 25) { search(id = "$attempt-$it") })
        }
        val summarized = createOrchestrator(many).generate(config, emptyList(), "q", true) { executed += it }
        assertEquals("partial evidence", summarized.exchange.messages.last().content)
        assertEquals(3, many.requests.size)
        assertEquals(40, executed.filterIsInstance<ChatEvent.ToolFinished>().size)
        val final = many.requests.last()
        assertTrue(final.tools.isEmpty())
        assertEquals((0 until 40).map { "1-$it" }, final.messages.filter { it.role == LlmRole.TOOL }.map { it.toolCallId })
        assertEquals(40, final.messages.sumOf { it.toolCalls.size })
    }

    @Test fun rejectsAnOversizedPromptBeforeSendingIt() = runTest {
        val client = ScriptedClient { _, _ -> error("unexpected request") }
        val orchestrator = createOrchestrator(client)
        assertTrue(runCatching { orchestrator.generate(config, emptyList(), "大".repeat(33_000), true) {} }.exceptionOrNull() is ChatLimitReached)
        assertTrue(client.requests.isEmpty())
    }

    @Test fun compactsOldResultsAndPreservesRecentPagesAndProtocolPairing() = runTest {
        catalog.models = listOf(ModelSummary("lab/a", "a".repeat(13_000)), ModelSummary("lab/z", "Z"))
        val client = ScriptedClient { attempt, _ ->
            if (attempt <= 7) emitCalls(List(2) { search("""{"limit":1}""", "$attempt-$it") })
            else emit(LlmChunk("answer", "stop"))
        }
        val events = mutableListOf<ChatEvent>()
        val completed = createOrchestrator(client).generate(config, emptyList(), "q", true) { events += it }
        assertEquals("answer", completed.exchange.messages.last().content)
        assertEquals(8, client.requests.size)
        assertEquals(1, catalog.searches)
        val final = client.requests.last()
        val results = final.messages.filter { it.role == LlmRole.TOOL }
        assertEquals(14, results.size)
        assertEquals(final.messages.flatMap { it.toolCalls }.map { it.id }, results.map { it.toolCallId })
        assertTrue(final.tools.isNotEmpty())
        val first = Json.parseToJsonElement(results.first().content!!).jsonObject
        assertEquals(JsonPrimitive(true), first["compacted"])
        assertTrue("data_ref" in first)
        assertTrue("next_cursor" in first.getValue("data").jsonObject)
        assertFalse("models" in first.getValue("data").jsonObject)
        assertTrue(results.last().content!!.contains("lab/a"))
        val original = events.filterIsInstance<ChatEvent.ToolFinished>().first { it.callId == results.first().toolCallId }
        val originalContent = Json.parseToJsonElement(original.result.toContent()).jsonObject
        assertTrue(originalContent.getValue("data").jsonObject.getValue("models").toString().contains("lab/a"))
        assertFalse("compacted" in originalContent)
    }

    @Test fun emitsVisibleReasoningWithoutPuttingItInTheRequestContext() = runTest {
        val client = ScriptedClient { attempt, _ ->
            if (attempt == 1) {
                emit(LlmChunk(reasoning = "checking the catalog"))
                emitCalls(listOf(search()))
            } else {
                emit(LlmChunk(content = "answer", finishReason = "stop", reasoning = "comparing the results"))
            }
        }
        val events = mutableListOf<ChatEvent>()
        val completion = createOrchestrator(client).generate(config, emptyList(), "q", true) { events += it }
        assertEquals(listOf("checking the catalog", "comparing the results"),
            events.filterIsInstance<ChatEvent.ReasoningDelta>().map { it.text })
        assertEquals(listOf(false, true), events.filterIsInstance<ChatEvent.ReasoningDelta>().map { it.completeInChunk })
        assertTrue(events.indexOf(ChatEvent.ReasoningEnded) in 1 until events.indexOfFirst { it is ChatEvent.ToolStarted })
        assertEquals("answer", (events.last() as ChatEvent.TextDelta).text)
        assertTrue(client.requests.last().messages.none { it.content.orEmpty().contains("checking the catalog") })
        assertEquals("answer", completion.exchange.messages.last().content)
    }

    @Test fun plainReplyCanStreamBeyondTheFormerTextLimit() = runTest {
        val answer = "文".repeat(30_000)
        val client = ScriptedClient { _, _ -> emit(LlmChunk(answer, "stop")) }
        val completed = createOrchestrator(client).generate(config, emptyList(), "q", false) {}
        assertEquals(answer, completed.exchange.messages.last().content)
        assertEquals(1, client.requests.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun independentReadsOverlapInFourSlotsAndResultsUseOriginalCallOrder() = runTest {
        val gates = List(5) { CompletableDeferred<Unit>() }
        val reading = mutableListOf<Int>()
        val tool = object : ReadOnlyTool {
            override val name = "read"
            override val description = "Test read"
            override val parameters = mapOf("index" to ToolParameter.integer("Index", 0, 4))
            override suspend fun execute(arguments: JsonObject, session: ToolSession): ToolResult {
                val index = arguments.getValue("index").jsonPrimitive.content.toInt()
                reading += index
                gates[index].await()
                return if (index == 1) ToolResult.Failure(ToolError.QUERY_FAILED)
                else ToolResult.Success(JsonPrimitive(index))
            }
        }
        val client = ScriptedClient { attempt, _ ->
            if (attempt == 1) emitCalls(List(5) { LlmToolCall("call-$it", tool.name, """{"index":$it}""") })
            else emit(LlmChunk("answer", "stop"))
        }
        val executor = ToolExecutor(ToolRegistry(setOf(tool)), Dispatchers.Unconfined)
        val events = mutableListOf<ChatEvent>()
        val job = launch { ChatOrchestrator(client, executor, clock).generate(config, emptyList(), "q", true) { events += it } }
        runCurrent()
        assertEquals(listOf(0, 1, 2, 3), reading)
        gates[1].complete(Unit)
        runCurrent()
        assertEquals(listOf(0, 1, 2, 3, 4), reading)
        val firstFinished = events.filterIsInstance<ChatEvent.ToolFinished>().single()
        assertEquals("call-1", firstFinished.callId)
        assertEquals(ToolResult.Failure(ToolError.QUERY_FAILED), firstFinished.result)
        assertEquals(1, client.requests.size)
        gates.forEach { it.complete(Unit) }
        job.join()
        assertEquals((0..4).map { "call-$it" }, events.filterIsInstance<ChatEvent.ToolStarted>().map { it.callId })
        assertEquals((0..4).map { "call-$it" }, client.requests.last().messages.filter { it.role == LlmRole.TOOL }.map { it.toolCallId })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun scoresPricesAndDetailCoalesceAnInFlightReadOfTheSameModel() = runTest {
        val gate = CompletableDeferred<Unit>()
        catalog.beforeDetailRead = { gate.await() }
        val calls = listOf("get_model_benchmarks", "get_model_prices", "get_model_detail")
            .map { LlmToolCall(it, it, """{"id":"deepseek/v3"}""") }
        val client = ScriptedClient { attempt, _ ->
            if (attempt == 1) emitCalls(calls) else emit(LlmChunk("answer", "stop"))
        }
        val events = mutableListOf<ChatEvent>()
        val job = launch { createOrchestrator(client).generate(config, emptyList(), "q", true) { events += it } }
        runCurrent()
        assertEquals(1, catalog.detailReads)
        assertEquals(3, events.filterIsInstance<ChatEvent.ToolStarted>().size)
        assertTrue(events.none { it is ChatEvent.ToolFinished })
        gate.complete(Unit)
        job.join()
        assertEquals(1, catalog.detailReads)
        assertEquals(3, events.filterIsInstance<ChatEvent.ToolFinished>().count { it.result is ToolResult.Success })
    }

    @Test fun contextTrimsWholeExchangesAndPlainModeOmitsHistoricalToolMessages() = runTest {
        val native = LlmResponseContext(config.protocol, config.responseScope(), JsonArray(emptyList()))
        val current = exchange("recent", "latest", "call").let { exchange ->
            ChatExchange(exchange.messages.map {
                if (it.role == LlmRole.ASSISTANT) it.copy(responseContext = native) else it
            })
        }
        val old = exchange("old", "a".repeat(98_000), "old-call")
        val client = ScriptedClient { _, _ -> emit(LlmChunk("answer", "stop")) }
        val orchestrator = createOrchestrator(client)
        orchestrator.generate(config, listOf(old, current), "next", true) {}
        assertEquals(current.messages, client.requests.single().messages.drop(1).dropLast(1))
        orchestrator.generate(config, listOf(current), "next", false) {}
        assertTrue(client.requests.last().tools.isEmpty())
        assertEquals(listOf(current.messages.first(), LlmMessage(LlmRole.ASSISTANT, "latest"), LlmMessage(LlmRole.USER, "next")),
            client.requests.last().messages.drop(1))
    }

    @Test fun restoredForeignToolHistoryReplaysOnlyVisibleText() = runTest {
        val scope = LlmProtocol.OPENAI_RESPONSES
        val original = LlmConfig(config.baseUrl, config.apiKey, config.modelId, protocol = scope)
        val legacy = exchange("recent", "latest", "call")
        val messages = legacy.messages.map { message ->
            if (message.role == LlmRole.ASSISTANT) message.copy(responseContext =
                LlmResponseContext(scope, original.responseScope(), JsonArray(emptyList())))
            else message
        }
        val stored = requireNotNull(decodeExchange(encodeExchange(ChatExchange(messages))))
        val client = ScriptedClient { _, _ -> emit(LlmChunk("answer", "stop")) }
        val orchestrator = createOrchestrator(client)
        orchestrator.generate(original, listOf(stored), "next", true) {}
        assertEquals(messages, client.requests.last().messages.drop(1).dropLast(1))
        val foreign = listOf(
            config,
            LlmConfig(original.baseUrl, original.apiKey, "different-model", protocol = scope),
            LlmConfig("https://another.example/v1", original.apiKey, original.modelId, protocol = scope),
        )
        for (candidate in foreign) {
            orchestrator.generate(candidate, listOf(stored), "next", true) {}
            assertEquals(listOf(messages.first(), LlmMessage(LlmRole.ASSISTANT, "latest")),
                client.requests.last().messages.drop(1).dropLast(1))
        }
        orchestrator.generate(original, listOf(legacy), "next", true) {}
        assertEquals(listOf(messages.first(), LlmMessage(LlmRole.ASSISTANT, "latest")),
            client.requests.last().messages.drop(1).dropLast(1))
    }

    @Test fun toolRoundUsageMergesSnapshotsAndSumsOnlyReportedCounts() = runTest {
        val client = ScriptedClient { attempt, _ ->
            if (attempt == 1) {
                emit(LlmChunk(usage = LlmUsage(8, 1, null, cachedInputTokens = 3, reasoningTokens = 2)))
                emit(LlmChunk(usage = LlmUsage(null, 4, 12, cachedInputTokens = 0)))
                emitCalls(listOf(search()))
            } else {
                emit(LlmChunk("answer", "stop", LlmUsage(12, 6, 18, cachedInputTokens = 2)))
            }
        }
        val result = createOrchestrator(client).generate(config, emptyList(), "question", true) {}
        assertEquals(LlmUsage(20, 10, 30, cachedInputTokens = 2), result.usage)
    }

    @Test fun currentLocalTimeIsSharedByToolRequestsAndRefreshedForTheNextTurn() = runTest {
        val firstTime = Instant.parse("2026-10-19T23:59:59Z")
        val nextTime = firstTime.plusSeconds(2)
        var now = firstTime
        val client = ScriptedClient { attempt, _ ->
            if (attempt == 1) {
                now = nextTime
                emitCalls(listOf(search()))
            } else {
                emit(LlmChunk("answer", "stop"))
            }
        }
        val orchestrator = createOrchestrator(client, InstantSource { now }.withZone(ZoneOffset.UTC))
        val first = orchestrator.generate(config, emptyList(), "question", true) {}
        orchestrator.generate(config, listOf(first.exchange), "next", false) {}

        val systemMessages = client.requests.map { request ->
            assertEquals(LlmRole.SYSTEM, request.messages.first().role)
            request.messages.filter { it.role == LlmRole.SYSTEM }.single()
        }
        assertEquals(systemMessages[0], systemMessages[1])
        assertTrue(systemMessages[0].content.orEmpty().contains("local catalog"))
        assertFalse(systemMessages[2].content.orEmpty().contains("local catalog"))
        assertEquals(listOf(firstTime, firstTime, nextTime).map { it.atZone(ZoneId.systemDefault()).toOffsetDateTime() },
            systemMessages.map { OffsetDateTime.parse(it.content.orEmpty().substringAfterLast(": ")) })
        assertFalse(first.exchange.messages.any { it.role == LlmRole.SYSTEM })
    }

    @Test fun cancellationWhileReadingCatalogStopsQueryAndSkipsFollowUp() = runTest {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        catalog.search = {
            started.complete(Unit)
            try { awaitCancellation() } finally { stopped.complete(Unit) }
        }
        val client = ScriptedClient { _, _ -> emitCalls(listOf(search())) }
        val events = mutableListOf<ChatEvent>()
        val job = launch {
            createOrchestrator(client).generate(config, emptyList(), "q", true) { events += it }
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(stopped.isCompleted)
        assertEquals(1, client.requests.size)
        assertTrue(events.single() is ChatEvent.ToolStarted)
    }

    @Test fun aBrokenStreamDoesNotExecuteEvenWhenItEmittedACompleteCall() = runTest {
        val client = ScriptedClient { _, _ ->
            emitCalls(listOf(search()))
            throw LlmException.Network()
        }
        val error = runCatching { createOrchestrator(client).generate(config, emptyList(), "q", true) {} }
        assertTrue(error.exceptionOrNull() is LlmException.Network)
        assertEquals(1, client.requests.size)
        assertEquals(0, catalog.searches)
    }

    @Test fun entireTurnTimesOutAndStopsTheRequest() = runTest {
        val client = ScriptedClient { _, _ -> awaitCancellation() }
        val result = runCatching { createOrchestrator(client).generate(config, emptyList(), "q", true) {} }
        assertTrue(result.exceptionOrNull() is LlmException.Timeout)
        assertEquals(1, client.requests.size)
    }

    private fun createOrchestrator(client: LlmClient, clock: Clock = this.clock) =
        ChatOrchestrator(client, catalogExecutor(catalog), clock)

    private data class Scenario(val question: String, val calls: List<LlmToolCall>, val expectedIds: List<String>)

    private class ScriptedClient(private val script: suspend FlowCollector<LlmChunk>.(Int, LlmRequest) -> Unit) : LlmClient {
        val requests = mutableListOf<LlmRequest>()
        override suspend fun complete(config: LlmConfig, request: LlmRequest): LlmResponse = error("stream only")
        override fun stream(config: LlmConfig, request: LlmRequest) = flow {
            requests += request
            script(requests.size, request)
        }
    }

    private suspend fun FlowCollector<LlmChunk>.emitCalls(calls: List<LlmToolCall>) {
        emit(LlmChunk(finishReason = "tool_calls", toolCalls = calls))
    }

    private fun exchange(user: String, answer: String, callId: String) = ChatExchange(listOf(
        LlmMessage(LlmRole.USER, user),
        LlmMessage(LlmRole.ASSISTANT, null, listOf(search(id = callId))),
        LlmMessage(LlmRole.TOOL, """{"ok":true}""", toolCallId = callId),
        LlmMessage(LlmRole.ASSISTANT, answer),
    ))

    private fun search(arguments: String = "{}", id: String = "search") = LlmToolCall(id, "search_models", arguments)
    private fun toolEvent(calls: List<LlmToolCall>) = event(buildJsonObject {
        putJsonArray("tool_calls") {
            calls.forEachIndexed { index, call ->
                add(buildJsonObject {
                    put("index", index)
                    put("id", call.id)
                    put("type", "function")
                    putJsonObject("function") {
                        put("name", call.name)
                        put("arguments", call.arguments)
                    }
                })
            }
        }
    })

    private fun textEvent(text: String) = event(JsonObject(mapOf("content" to JsonPrimitive(text))))
    private fun finish(reason: String) = event(JsonObject(emptyMap()), reason)

    private fun event(delta: JsonObject, reason: String? = null) = buildJsonObject {
        putJsonArray("choices") {
            add(buildJsonObject {
                put("index", 0)
                put("delta", delta)
                reason?.let { put("finish_reason", it) }
            })
        }
    }

    private fun sse(vararg events: JsonObject) = MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
        .body(events.joinToString("") { "data: $it\n\n" } + "data: [DONE]\n\n").build()

    private fun RecordedRequest.bodyJson() = Json.parseToJsonElement(body!!.utf8()).jsonObject
    private fun MockWebServer.body() = takeRequest().bodyJson()
    private fun JsonObject.messages() = getValue("messages").jsonArray.map { it.jsonObject }
    private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content
}
