package io.github.chenlongapps.modelatlas.ai.orchestration

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.openai.OpenAiCompatibleClient
import io.github.chenlongapps.modelatlas.ai.tools.AssistantComponentType
import io.github.chenlongapps.modelatlas.ai.tools.FakeToolCatalog
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import io.github.chenlongapps.modelatlas.ai.tools.catalogExecutor
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import java.time.Clock
import java.time.Instant
import java.time.InstantSource
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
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
            val client = OpenAiCompatibleClient(OkHttpClient(), Dispatchers.IO)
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
            val orchestrator = createOrchestrator(OpenAiCompatibleClient(OkHttpClient(), Dispatchers.IO))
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
            val orchestrator = createOrchestrator(OpenAiCompatibleClient(OkHttpClient(), Dispatchers.IO))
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

    @Test fun boundsRoundsAndExecutionsBeforeExecutingAnyOfAnOverBudgetBatch() = runTest {
        val executed = mutableListOf<ChatEvent>()
        val client = ScriptedClient { attempt, _ -> emitCalls(listOf(search(id = "call-$attempt"))) }
        val orchestrator = createOrchestrator(client)
        assertTrue(runCatching { orchestrator.generate(config, emptyList(), "q", true) { executed += it } }.exceptionOrNull() is ChatLimitReached)
        assertEquals(6, client.requests.size)
        assertEquals(5, executed.filterIsInstance<ChatEvent.ToolFinished>().size)
        assertEquals(1, catalog.searches)

        executed.clear()
        catalog.searches = 0
        val many = ScriptedClient { attempt, _ -> emitCalls(List(if (attempt == 1) 6 else 5) { search(id = "$attempt-$it") }) }
        assertTrue(runCatching { createOrchestrator(many).generate(config, emptyList(), "q", true) { executed += it } }
            .exceptionOrNull() is ChatLimitReached)
        assertEquals(2, many.requests.size)
        assertEquals(6, executed.filterIsInstance<ChatEvent.ToolFinished>().size)
        assertEquals(1, catalog.searches)
    }

    @Test fun rejectsOversizedActiveContextAndLimitsAggregateToolResults() = runTest {
        val client = ScriptedClient { _, _ -> emitCalls(List(4) { search(id = "call-$it") }) }
        val orchestrator = createOrchestrator(client)
        assertTrue(runCatching { orchestrator.generate(config, emptyList(), "大".repeat(33_000), true) {} }.exceptionOrNull() is ChatLimitReached)
        assertTrue(client.requests.isEmpty())
        catalog.models = listOf(ModelSummary("lab/a", "a".repeat(13_000)))
        assertTrue(runCatching { orchestrator.generate(config, emptyList(), "q", true) {} }.exceptionOrNull() is ChatLimitReached)
        assertEquals(1, client.requests.size)
        assertEquals(1, catalog.searches)
    }

    @Test fun contextTrimsWholeExchangesAndPlainModeOmitsHistoricalToolMessages() = runTest {
        val current = exchange("recent", "latest", "call")
        val old = exchange("old", "a".repeat(98_000), "old-call")
        val client = ScriptedClient { _, _ -> emit(LlmChunk("answer", "stop")) }
        val orchestrator = createOrchestrator(client)
        orchestrator.generate(config, listOf(old, current), "next", true) {}
        assertEquals(current.messages, client.requests.single().messages.drop(1).dropLast(1))
        orchestrator.generate(config, listOf(current), "next", false) {}
        assertTrue(client.requests.last().tools.isEmpty())
        assertEquals(listOf(current.messages.first(), current.messages.last(), LlmMessage(LlmRole.USER, "next")),
            client.requests.last().messages.drop(1))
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
