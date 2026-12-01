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
import io.github.chenlongapps.modelatlas.ai.ProtocolLlmClient
import io.github.chenlongapps.modelatlas.ai.anthropic.AnthropicMessagesClient
import io.github.chenlongapps.modelatlas.ai.gemini.GeminiGenerateContentClient
import io.github.chenlongapps.modelatlas.ai.openai.OpenAiCompatibleClient
import io.github.chenlongapps.modelatlas.ai.responses.OpenAiResponsesClient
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
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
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
import okhttp3.Call
import okhttp3.EventListener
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

    @Test fun distinctLookupsCanExceedSixteenRoundsAndSixtyFourExecutions() = runTest {
        val client = ScriptedClient { attempt, request ->
            assertTrue(request.tools.isNotEmpty())
            if (attempt <= 20) emitCalls(List(4) {
                search("""{"query":"lookup-$attempt-$it"}""", "$attempt-$it")
            }) else emit(LlmChunk("answer", "stop"))
        }
        val completion = createOrchestrator(client).generate(config, emptyList(), "q", true) {}
        val followUp = client.requests.last()
        val callIds = followUp.messages.flatMap { it.toolCalls }.map { it.id }
        assertEquals(80, callIds.size)
        assertEquals(callIds, followUp.messages.filter { it.role == LlmRole.TOOL }.map { it.toolCallId })
        assertEquals(21, client.requests.size)
        assertEquals("answer", completion.exchange.messages.last().content)
    }

    @Test fun repeatedLookupIgnoresCallIdsJsonKeyOrderAndRandomResultReferences() = runTest {
        val client = ScriptedClient { attempt, request ->
            if (request.tools.isEmpty()) emit(LlmChunk("answer", "stop"))
            else {
                assertTrue(attempt <= 4)
                val arguments = if (attempt % 2 == 0) """{ "limit": 1, "query": "lab" }"""
                    else """{"query":"lab","limit":1}"""
                emitCalls(listOf(search(arguments, "call-$attempt")))
            }
        }
        val completed = createOrchestrator(client).generate(config, emptyList(), "q", true) {}
        val final = client.requests.last()
        assertEquals("answer", completed.exchange.messages.last().content)
        assertEquals(5, client.requests.size)
        assertTrue(final.tools.isEmpty())
        assertTrue(final.messages.first().content!!.contains("Tool use has ended"))
        val results = final.messages.filter { it.role == LlmRole.TOOL }
        assertEquals((1..4).map { "call-$it" }, results.map { it.toolCallId })
        assertEquals(4, final.messages.sumOf { it.toolCalls.size })
        val payloads = results.map { Json.parseToJsonElement(it.content!!).jsonObject }
        assertEquals(4, payloads.map { it.getValue("data_ref") }.distinct().size)
        assertEquals(4, payloads.map { it.getValue("data").jsonObject.getValue("next_cursor") }.distinct().size)
    }

    @Test fun alternatingCallsAreDetectedAcrossDifferentBatchBoundaries() = runTest {
        val client = ScriptedClient { attempt, request ->
            if (request.tools.isEmpty()) emit(LlmChunk("summary", "stop"))
            else {
                val queries = when (attempt) {
                    1, 4 -> listOf("first")
                    2 -> listOf("second", "first")
                    3, 5 -> listOf("second")
                    else -> error("expected final answer request")
                }
                emitCalls(queries.mapIndexed { index, query -> search("""{"query":"$query"}""", "$attempt-$index") })
            }
        }
        val completed = createOrchestrator(client).generate(config, emptyList(), "q", true) {}
        val final = client.requests.last()
        assertEquals("summary", completed.exchange.messages.last().content)
        assertEquals(6, client.requests.size)
        assertTrue(final.tools.isEmpty())
        val ids = final.messages.flatMap { it.toolCalls }.map { it.id }
        assertEquals(listOf("1-0", "2-0", "2-1", "3-0", "4-0", "5-0"), ids)
        assertEquals(ids, final.messages.filter { it.role == LlmRole.TOOL }.map { it.toolCallId })
    }

    @Test fun newCursorsAndDisplayReferencesDoNotHideToolCycles() = runTest {
        for (revisitPage in listOf(true, false)) {
            val usedReferences = mutableListOf<JsonPrimitive>()
            val client = ScriptedClient { attempt, request ->
                if (request.tools.isEmpty()) emit(LlmChunk("summary", "stop"))
                else {
                    check(attempt <= 6) { "Expected summary for repeated tool calls" }
                    val id = "call-$attempt"
                    val call = if (attempt % 2 == 1) search("""{"limit":1}""", id) else {
                        val previous = Json.parseToJsonElement(request.messages.last().content!!).jsonObject
                        if (revisitPage) {
                            val cursor = previous.getValue("data").jsonObject.getValue("next_cursor").jsonPrimitive
                            usedReferences += cursor
                            search("""{"limit":1,"cursor":$cursor}""", id)
                        } else {
                            val ref = previous.getValue("data_ref").jsonPrimitive
                            usedReferences += ref
                            LlmToolCall(id, "show_data", """{"component_type":"model_list","data_refs":[$ref]}""")
                        }
                    }
                    emitCalls(listOf(call))
                }
            }
            val events = mutableListOf<ChatEvent>()
            val result = createOrchestrator(client).generate(config, emptyList(), "q", true) { events += it }
            val final = client.requests.last()
            assertEquals("summary", result.exchange.messages.last().content)
            assertEquals(7, client.requests.size)
            assertTrue(final.tools.isEmpty())
            assertEquals(3, usedReferences.distinct().size)
            val ids = (1..6).map { "call-$it" }
            assertEquals(ids, final.messages.flatMap { it.toolCalls }.map { it.id })
            assertEquals(ids, final.messages.filter { it.role == LlmRole.TOOL }.map { it.toolCallId })
            assertEquals(if (revisitPage) 0 else 3, events.filterIsInstance<ChatEvent.DataComponent>().size)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun toolTimeoutAllowsRetriesAndAChangedResultCountsAsProgress() = runTest {
        val tool = object : ReadOnlyTool {
            override val name = "lookup"
            override val description = "Look up a model."
            override val parameters = emptyMap<String, ToolParameter>()
            var attempts = 0
            override suspend fun execute(arguments: JsonObject, session: ToolSession): ToolResult {
                val attempt = ++attempts
                if (attempt <= 3) awaitCancellation()
                return ToolResult.Success(JsonPrimitive(attempt))
            }
        }
        val client = ScriptedClient { attempt, request ->
            assertTrue(request.tools.isNotEmpty())
            if (attempt <= 8) emitCalls(listOf(LlmToolCall("call-$attempt", tool.name, "{}")))
            else emit(LlmChunk("recovered", "stop"))
        }
        val executor = ToolExecutor(ToolRegistry(setOf(tool)), StandardTestDispatcher(testScheduler))
        val events = mutableListOf<ChatEvent>()
        ChatOrchestrator(client, executor, clock).generate(config, emptyList(), "q", true) { events += it }
        val results = events.filterIsInstance<ChatEvent.ToolFinished>().map { it.result }
        assertEquals(List(3) { ToolResult.Failure(ToolError.TIMEOUT) }, results.take(3))
        assertEquals((4..8).map { ToolResult.Success(JsonPrimitive(it)) }, results.drop(3))
        assertEquals(45_000L, testScheduler.currentTime)
    }

    @Test fun largePromptAndEveryPageAreSentInFullWithPairedResults() = runTest {
        catalog.models = (1..8).map { ModelSummary("lab/item-$it", "x".repeat(13_000)) }
        val user = "大".repeat(33_000)
        val client = ScriptedClient { attempt, request ->
            assertTrue(request.tools.isNotEmpty())
            if (attempt == 1) emitCalls(listOf(search("""{"limit":1}""", "page-1")))
            else if (attempt <= 8) {
                val previous = Json.parseToJsonElement(request.messages.last().content!!).jsonObject
                val cursor = previous.getValue("data").jsonObject.getValue("next_cursor")
                emitCalls(listOf(search("""{"limit":1,"cursor":$cursor}""", "page-$attempt")))
            } else emit(LlmChunk("answer", "stop"))
        }
        val completion = createOrchestrator(client).generate(config, emptyList(), user, true) {}
        val final = client.requests.last()
        val results = final.messages.filter { it.role == LlmRole.TOOL }
        assertEquals(user, client.requests.first().messages.last().content)
        assertEquals(9, client.requests.size)
        assertEquals(8, results.size)
        assertEquals(1, catalog.searches)
        assertEquals(final.messages.flatMap { it.toolCalls }.map { it.id }, results.map { it.toolCallId })
        assertTrue(results.sumOf { it.content!!.length } > 96 * 1024)
        results.forEachIndexed { index, result ->
            val payload = Json.parseToJsonElement(result.content!!).jsonObject
            val page = payload.getValue("data").jsonObject
            assertTrue(page.getValue("models").toString().contains("lab/item-" + (index + 1)))
            assertTrue("data_ref" in payload)
        }
        assertEquals(final.messages.drop(1), completion.exchange.messages.dropLast(1))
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

    @Test fun repeatedTextOrReasoningStopsCollectionAndKeepsTheStreamedPrefix() = runTest {
        val fragment = "The catalog reports the following facts about model capabilities, pricing, " +
            "and published benchmark results for this test conversation. "
        for (reasoning in listOf(false, true)) {
            val prefix = "A useful opening. "
            val output = prefix + fragment.repeat(6)
            var collected = true
            val client = ScriptedClient { _, _ ->
                try {
                    for (delta in output.chunked(17)) {
                        emit(if (reasoning) LlmChunk(reasoning = delta) else LlmChunk(content = delta))
                    }
                    awaitCancellation()
                } finally {
                    collected = false
                }
            }
            val events = mutableListOf<ChatEvent>()
            val result = runCatching {
                createOrchestrator(client).generate(config, emptyList(), "q", false) { events += it }
            }
            assertTrue(result.exceptionOrNull() is ChatTextLoop)
            assertFalse(collected)
            val partial = if (reasoning) events.filterIsInstance<ChatEvent.ReasoningDelta>().joinToString("") { it.text }
                else events.filterIsInstance<ChatEvent.TextDelta>().joinToString("") { it.text }
            assertTrue(partial.startsWith(prefix + fragment.repeat(4)))
            assertTrue(output.startsWith(partial))
            assertTrue(partial.length < output.length)
            assertEquals(1, client.requests.size)
        }
    }

    @Test fun shortReasoningLoopAcrossSseFramesCancelsTheInFlightCall() = runBlocking {
        MockWebServer().use { server ->
            val cancelled = CompletableDeferred<Unit>()
            val http = OkHttpClient.Builder().eventListener(object : EventListener() {
                override fun canceled(call: Call) { cancelled.complete(Unit) }
            }).build()
            val opening = "先核对已有依据。"
            val variants = listOf("再想一下。", "再 想 一下。", "再想\n一下。")
            val output = opening + (0 until 220).joinToString("") { variants[it % variants.size] }
            val initialFrames = output.chunked(23).joinToString("") { delta ->
                "data: " + event(JsonObject(mapOf("reasoning_content" to JsonPrimitive(delta)))) + "\n\n"
            }
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
                .body(initialFrames + ": stream stays open\n\n")
                .throttleBody(initialFrames.encodeToByteArray().size.toLong(), 5, TimeUnit.SECONDS).build())
            server.start()

            val client = OpenAiCompatibleClient(LlmTransport(http, Dispatchers.IO))
            val config = LlmConfig(server.url("/v1").toString(), "fake", "mock-model")
            val events = mutableListOf<ChatEvent>()
            val failure = withTimeout(3_000) {
                runCatching {
                    createOrchestrator(client).generate(config, emptyList(), "q", false) { events += it }
                }.exceptionOrNull().also { cancelled.await() }
            }
            assertTrue(failure is ChatTextLoop)
            val partial = events.filterIsInstance<ChatEvent.ReasoningDelta>().joinToString("") { it.text }
            assertTrue(partial.startsWith(opening))
            assertTrue(output.startsWith(partial))
            assertTrue(partial.length < output.length)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun repeatedParagraphsBeyondTheFormerDetectionWindowStopBeforeStreamEnds() = runTest {
        val paragraph = (1..120).joinToString("\n") { "Model $it: repeat the same data and notes." }
        val length = paragraph.count { !it.isWhitespace() }
        assertTrue(length in 2_049..4_096)
        val client = ScriptedClient { _, _ ->
            repeat(5) { emit(LlmChunk(content = paragraph + "\n")) }
            awaitCancellation()
        }
        val events = mutableListOf<ChatEvent>()
        val failure = runCatching {
            createOrchestrator(client).generate(config, emptyList(), "q", false) { events += it }
        }.exceptionOrNull()
        assertTrue(failure is ChatTextLoop)
        val partial = events.filterIsInstance<ChatEvent.TextDelta>().joinToString("") { it.text }
        assertTrue(partial.startsWith((paragraph + "\n").repeat(4)))
        assertTrue(partial.length < (paragraph.length + 1) * 5)
    }

    @Test fun quotedRepetitionAndShortMarkdownPatternsCanFinishNormally() = runTest {
        val quoted = "This intentionally repeated quote preserves the original wording from a long passage, " +
            "including the attribution and the closing quotation marks. "
        val answer = quoted.repeat(3) + "---\n".repeat(1_000) + "\n" + "请重试。".repeat(8) + " Closing observations."
        val client = ScriptedClient { _, _ ->
            // 同一段出现在推理与正文也不合计为连续重复。
            emit(LlmChunk(reasoning = quoted.repeat(3)))
            emit(LlmChunk(content = answer, finishReason = "stop"))
        }
        val completed = createOrchestrator(client).generate(config, emptyList(), "q", false) {}
        assertEquals(answer, completed.exchange.messages.last().content)
    }

    @Test fun plainReplyCanStreamBeyondTheFormerTextLimit() = runTest {
        val answer = (1..25_000).joinToString("\n") { "第 $it 行的正常文本，包含本行编号和正文。" }
        assertTrue(answer.encodeToByteArray().size > 512 * 1024)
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

    @Test fun contextKeepsAllExchangesAndPlainModeOmitsHistoricalToolMessages() = runTest {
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
        assertEquals(
            listOf(old.messages.first(), old.messages.last()) + current.messages,
            client.requests.single().messages.drop(1).dropLast(1),
        )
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

    @Test fun contextErrorsFromAllProtocolsAreTypedAndDoNotResendOrTrim() = runBlocking {
        val errors = mapOf(
            LlmProtocol.CHAT_COMPLETIONS to """{"code":"context_length_exceeded","message":"private diagnostic"}""",
            LlmProtocol.OPENAI_RESPONSES to """{"code":"context_length_exceeded","message":"private diagnostic"}""",
            LlmProtocol.ANTHROPIC_MESSAGES to """{"type":"invalid_request_error","message":"prompt is too long"}""",
            LlmProtocol.GEMINI_GENERATE_CONTENT to
                """{"code":400,"status":"INVALID_ARGUMENT","message":"The input token count (200000) exceeds the maximum number of tokens allowed (32768)."}""",
        )
        val transport = LlmTransport(OkHttpClient(), Dispatchers.IO)
        val client = ProtocolLlmClient(
            OpenAiCompatibleClient(transport), OpenAiResponsesClient(transport),
            AnthropicMessagesClient(transport), GeminiGenerateContentClient(transport),
        )
        val history = listOf(ChatExchange(listOf(
            LlmMessage(LlmRole.USER, "old question marker"),
            LlmMessage(LlmRole.ASSISTANT, "old answer"),
        )))
        for ((protocol, error) in errors) {
            MockWebServer().use { server ->
                server.start()
                val config = LlmConfig(server.url("/v1").toString(), "fake", "mock-model", protocol = protocol)
                val inlineError = when (protocol) {
                    LlmProtocol.CHAT_COMPLETIONS, LlmProtocol.GEMINI_GENERATE_CONTENT ->
                        """{"error":$error}"""
                    LlmProtocol.OPENAI_RESPONSES -> """{"type":"response.failed","response":{"error":$error}}"""
                    LlmProtocol.ANTHROPIC_MESSAGES -> """{"type":"error","error":$error}"""
                }
                server.enqueue(MockResponse.Builder().code(400).body("""{"error":$error}""").build())
                server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
                    .body("data: $inlineError\n\n").build())
                server.enqueue(MockResponse.Builder().code(413).body("""{"error":{"message":"Payload too large"}}""").build())
                val orchestrator = createOrchestrator(client)
                repeat(3) { index ->
                    val failure = runCatching { orchestrator.generate(config, history, "new question", false) {} }.exceptionOrNull()
                    if (index < 2) assertTrue("$protocol: $failure", failure is LlmException.ContextExceeded)
                    else assertEquals(413, (failure as LlmException.Http).statusCode)
                    assertFalse(failure.toString().contains("private diagnostic"))
                    assertEquals(index + 1, server.requestCount)
                    assertTrue(server.takeRequest().body!!.utf8().contains("old question marker"))
                }
            }
        }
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
