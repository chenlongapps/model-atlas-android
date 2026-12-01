package io.github.chenlongapps.modelatlas.ai.responses

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmReasoningEffort
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmTimeouts
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.LlmUsage
import io.github.chenlongapps.modelatlas.ai.ProtocolLlmClient
import io.github.chenlongapps.modelatlas.ai.history.decodeExchange
import io.github.chenlongapps.modelatlas.ai.history.encodeExchange
import io.github.chenlongapps.modelatlas.ai.anthropic.AnthropicMessagesClient
import io.github.chenlongapps.modelatlas.ai.gemini.GeminiGenerateContentClient
import io.github.chenlongapps.modelatlas.ai.openai.OpenAiCompatibleClient
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatEvent
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatOrchestrator
import io.github.chenlongapps.modelatlas.ai.tools.FakeToolCatalog
import io.github.chenlongapps.modelatlas.ai.tools.catalogExecutor
import io.github.chenlongapps.modelatlas.ai.transport.LlmTransport
import java.time.Clock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Call
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okio.BufferedSink
import org.junit.Assert.*
import org.junit.Test

class OpenAiResponsesClientTest {
    private val request = LlmRequest(listOf(LlmMessage(LlmRole.USER, "Look up models")))

    @Test fun dispatchesBothProtocolsAndMapsPlainAndStreamedTextUsageAndReasoning() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            val summary = reasoning("a", "summary a")
            val output = "$summary,$answer"
            server.enqueue(sse(summaryDelta("summary ", "a"), summaryDelta("a", "a"), textDelta("ans", 1), textDelta("wer", 1),
                done(0, summary), done(1, answer), terminal(output = output)))
            server.enqueue(json(response(output = output)))
            server.enqueue(json("""{"choices":[{"index":0,"message":{"role":"assistant","content":"chat"},"finish_reason":"stop"}]}"""))

            val chunks = client.stream(config(server, LlmReasoningEffort.HIGH), request.copy(maxOutputTokens = 4096)).toList()
            assertEquals(listOf("ans", "wer"), chunks.map { it.content }.filter { it.isNotEmpty() })
            assertEquals("summary a", chunks.joinToString("") { it.reasoning })
            val end = chunks.single { it.finishReason != null }
            assertEquals("stop", end.finishReason)
            assertEquals(LlmUsage(10, 6, 16, 3, 2), end.usage)
            assertEquals(2, end.responseContext?.items?.size)
            val plain = client.complete(config(server), request)
            assertEquals("answer", plain.content)
            assertEquals("summary a", plain.reasoning)
            assertEquals(end.usage, plain.usage)
            assertEquals(end.responseContext, plain.responseContext)

            val legacy = LlmConfig(server.url("/gateway/v1").toString(), "mock-api-key", "custom-model")
            assertEquals("chat", client.complete(legacy, request).content)
            val sent = server.nextRequest()
            assertEquals("POST", sent.method)
            assertEquals("/gateway/v1/responses", sent.url.encodedPath)
            assertEquals("Bearer mock-api-key", sent.headers["Authorization"])
            assertEquals("text/event-stream", sent.headers["Accept"])
            val body = sent.jsonBody()
            assertEquals(JsonPrimitive("custom-model"), body["model"])
            assertEquals(JsonPrimitive(false), body["store"])
            assertEquals(JsonPrimitive(true), body["stream"])
            assertEquals(JsonPrimitive(4096), body["max_output_tokens"])
            assertEquals(JsonPrimitive("reasoning.encrypted_content"), body["include"]?.jsonArray?.single())
            assertEquals(JsonPrimitive("high"), body["reasoning"]?.jsonObject?.get("effort"))
            assertEquals(JsonPrimitive("auto"), body["reasoning"]?.jsonObject?.get("summary"))
            assertFalse("previous_response_id" in body)
            val plainRequest = server.nextRequest().jsonBody()
            assertFalse("reasoning" in plainRequest)
            assertEquals(body["include"], plainRequest["include"])
            assertEquals("/gateway/v1/chat/completions", server.nextRequest().url.encodedPath)
        }
    }

    @Test fun sendsMaximumEffortWithSummaryForCustomModel() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(json(response(output = answer)))
            client().complete(config(server, LlmReasoningEffort.MAX), request)
            val body = server.nextRequest().jsonBody()
            assertEquals(JsonPrimitive("custom-model"), body["model"])
            assertEquals(Json.parseToJsonElement("""{"effort":"max","summary":"auto"}"""), body["reasoning"])
        }
    }

    @Test fun reportsRejectedEffortWithoutReplayingTheStream() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(sse(
                """{"type":"error","param":"reasoning.effort","code":"unsupported_value","message":"private diagnostic"}""",
            ))
            val failure = runCatching {
                client().stream(config(server, LlmReasoningEffort.MAX), request).toList()
            }.exceptionOrNull()
            assertTrue(failure is LlmException.ThinkingRejected)
            assertFalse(failure.toString().contains("private diagnostic"))
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun interleavedToolBatchesReplayInOrderThroughOrchestratorAndHistoryCodec() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            // First reasoning item has no summary, and its ciphertext is supplied only by item.done.
            val hidden = reasoning("a", "")
            val a = function("a")
            val b = function("b")
            val c = function("c")
            val summary = reasoning("c", "summary c")
            server.enqueue(sse(
                done(0, hidden), added(1, function("a", "", "in_progress")), added(2, function("b", "", "in_progress")),
                argsDelta(1, "a", """{\"query\":"""), argsDelta(2, "b", """{\"query\":"""),
                argsDelta(1, "a", """\"a\"}"""), argsDelta(2, "b", """\"b\"}"""),
                done(2, b), done(1, a), terminal(output = "${reasoning("a", "", encrypted = false)},$a,$b"),
            ))
            server.enqueue(sse(summaryDelta("summary c"), done(0, summary), done(1, c), terminal(output = "$summary,$c")))
            server.enqueue(sse(textDelta("ans"), terminal(output = answer)))
            server.enqueue(sse(terminal(output = answer)))
            val catalog = FakeToolCatalog()
            val orchestrator = ChatOrchestrator(client(), catalogExecutor(catalog), Clock.systemUTC())
            val events = mutableListOf<ChatEvent>()
            val config = config(server, LlmReasoningEffort.LOW)
            val turn = orchestrator.generate(config, emptyList(), "Find models", true) { events += it }
            assertEquals("answer", turn.exchange.messages.last().content)
            assertEquals(listOf("call_a", "call_b", "call_c"), events.filterIsInstance<ChatEvent.ToolStarted>().map { it.callId })
            assertEquals(listOf("summary c"), events.filterIsInstance<ChatEvent.ReasoningDelta>().map { it.text })
            val restored = requireNotNull(decodeExchange(encodeExchange(turn.exchange)))
            assertEquals(turn.exchange, restored)
            orchestrator.generate(config, listOf(restored), "Continue", true) {}
            val tools = server.nextRequest().jsonBody().getValue("tools").jsonArray
            val search = tools.single { it.jsonObject["name"] == JsonPrimitive("search_models") }.jsonObject
            assertEquals(JsonPrimitive("function"), search["type"])
            assertEquals(JsonPrimitive(false), search["strict"])
            val firstBatch = listOf("rs_a", "fc_a", "fc_b", "call_a", "call_b")
            val allBatches = firstBatch + listOf("rs_c", "fc_c", "call_c")
            val second = server.nextRequest().jsonBody().input().drop(2)
            val third = server.nextRequest().jsonBody().input().drop(2)
            val reopened = server.nextRequest().jsonBody().input().drop(2)
            assertEquals(firstBatch, second.map(::itemId))
            assertEquals(allBatches, third.map(::itemId))
            assertEquals(allBatches + listOf("msg_probe", null), reopened.map(::itemId))
            assertEquals(Json.parseToJsonElement(hidden), second.first())
            assertEquals(Json.parseToJsonElement(summary), third[5])
            assertEquals(Json.parseToJsonElement(answer), reopened[8])
            third.filter { it["type"] == JsonPrimitive("function_call_output") }.forEach {
                val content = Json.parseToJsonElement((it.getValue("output") as JsonPrimitive).content).jsonObject
                assertEquals(JsonPrimitive(true), content["ok"])
            }
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun replaysNonStreamingOpaqueReasoningAndOmitsToolDefinitionsWhenUnset() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val hidden = reasoning("a", "")
            val function = function("a")
            server.enqueue(json(response(output = "$hidden,$function")))
            server.enqueue(json(response(output = answer)))
            val client = client()
            val config = config(server, LlmReasoningEffort.NONE)
            val result = client.complete(config, request)
            assertEquals("", result.reasoning)
            assertEquals(listOf(LlmToolCall("call_a", "search_models", """{"query":"a"}""")), result.toolCalls)
            client.complete(config, request.copy(messages = request.messages +
                LlmMessage(LlmRole.ASSISTANT, null, result.toolCalls, responseContext = result.responseContext) +
                LlmMessage(LlmRole.TOOL, """{"ok":true}""", toolCallId = "call_a")))
            val first = server.nextRequest().jsonBody()
            assertEquals(Json.parseToJsonElement("""{"effort":"none"}"""), first["reasoning"])
            val second = server.nextRequest().jsonBody()
            assertFalse("tools" in second)
            assertEquals(listOf("rs_a", "fc_a", "call_a"), second.input().drop(1).map(::itemId))
            assertEquals(Json.parseToJsonElement(hidden), second.input()[1])
        }
    }

    @Test fun retainsReasoningAcrossPlainTurnsButOnlyForTheOriginatingEndpointAndModel() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val hidden = reasoning("a", "")
            repeat(3) { server.enqueue(sse(terminal(output = "$hidden,$answer"))) }
            val orchestrator = ChatOrchestrator(client(), catalogExecutor(FakeToolCatalog()), Clock.systemUTC())
            val config = config(server)
            val first = orchestrator.generate(config, emptyList(), "First", false) {}
            val history = listOf(requireNotNull(decodeExchange(encodeExchange(first.exchange))))
            orchestrator.generate(config, history, "Second", false) {}
            orchestrator.generate(config(server, model = "other-model"), history, "Third", false) {}
            server.nextRequest()
            val same = server.nextRequest().jsonBody()
            val other = server.nextRequest().jsonBody()
            assertEquals(listOf("rs_a", "msg_probe", null), same.input().drop(2).map(::itemId))
            assertEquals(listOf(null, null), other.input().drop(2).map(::itemId))
            assertEquals(JsonPrimitive("answer"), other.input()[2]["content"])
        }
    }

    @Test fun toolLoopSummaryKeepsLargeReasoningItemsAndPairedResults() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val hidden = reasoning("a", "").replace("opaque-a", "x".repeat(100_000))
            server.enqueue(sse(terminal(output = "$hidden," + function("1", "{}"))))
            for (id in 2..4) server.enqueue(sse(terminal(output = function(id.toString(), "{}"))))
            server.enqueue(sse(terminal(output = answer)))
            val catalog = FakeToolCatalog()
            val orchestrator = ChatOrchestrator(client(), catalogExecutor(catalog), Clock.systemUTC())

            val completion = orchestrator.generate(config(server), emptyList(), "Question", true) {}
            assertEquals("answer", completion.exchange.messages.last().content)
            assertEquals(1, catalog.searches)
            assertEquals(5, server.requestCount)
            repeat(4) { assertTrue("tools" in server.nextRequest().jsonBody()) }
            val summaryRequest = server.nextRequest().jsonBody()
            assertFalse("tools" in summaryRequest)
            val replay = summaryRequest.input().drop(2)
            assertEquals(Json.parseToJsonElement(hidden), replay.first())
            assertEquals(listOf("rs_a") + (1..4).flatMap { listOf("fc_$it", "call_$it") }, replay.map(::itemId))
            assertTrue(replay.filter { it["type"] == JsonPrimitive("function_call_output") }.all {
                val payload = Json.parseToJsonElement(it.getValue("output").jsonPrimitive.content).jsonObject
                payload["ok"] == JsonPrimitive(true)
            })
        }
    }

    @Test fun rejectsFailedIncompleteCancelledMalformedOrTruncatedStreamsBeforeToolsCanRun() = runBlocking {
        val cases = listOf(
            terminal("failed") to LlmException.Remote::class.java,
            terminal("incomplete") to LlmException.Incomplete::class.java,
            terminal("cancelled") to LlmException.Terminated::class.java,
            """{"type":"error","code":"server_error","message":"private upstream detail"}""" to LlmException.Remote::class.java,
            """{"type":"response.completed","response":{"status":"in_progress","output":[]}}""" to LlmException.Protocol::class.java,
            terminal(output = "${function("a")},${function("b").replace("call_b", "call_a")}") to LlmException.Protocol::class.java,
            "{" to LlmException.Protocol::class.java,
            null to LlmException.Protocol::class.java,
        )
        MockWebServer().use { server ->
            server.start()
            val catalog = FakeToolCatalog()
            val orchestrator = ChatOrchestrator(client(), catalogExecutor(catalog), Clock.systemUTC())
            for ((event, type) in cases) {
                server.enqueue(sse(*listOfNotNull(textDelta("partial"), done(1, function("a")), event).toTypedArray()))
                val observed = mutableListOf<ChatEvent>()
                val failure = runCatching {
                    orchestrator.generate(config(server), emptyList(), "Question", true) { observed += it }
                }.exceptionOrNull()
                assertEquals(type, failure?.javaClass)
                generateSequence(failure) { it.cause }.forEach {
                    // 协程的栈追踪恢复可以附加一份同样脱敏的 LlmException。
                    assertTrue(it is LlmException)
                    assertFalse(it.toString().contains("private upstream detail"))
                }
                assertTrue(observed.none { it is ChatEvent.ToolStarted })
            }
            assertEquals(cases.size, server.requestCount)
            assertEquals(0, catalog.searches)
        }
    }

    @Test fun eachCollectionRequiresItsOwnTerminalAndUsesFinalSnapshotTextWithoutDuplication() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(sse(textDelta("ans"), terminal(output = answer)))
            server.enqueue(sse(textDelta("partial"), done(0, answer)))
            val flow = client().stream(config(server), request)
            assertEquals("answer", flow.toList().joinToString("") { it.content })
            val second = mutableListOf<LlmChunk>()
            assertTrue(runCatching { flow.toList(second) }.exceptionOrNull() is LlmException.Protocol)
            assertTrue(second.none { it.finishReason != null || it.responseContext != null })
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun outOfOrderPartsCanWaitForTheirEarlierOutputSlot() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val second = answer.replace("msg_probe", "msg_second").replace("answer", "second")
            val frames = sse(
                textDelta("second", index = 1).replace("msg_probe", "msg_second"),
                textDelta("answer"),
                terminal(output = "$answer,$second"),
            )
            server.enqueue(frames)
            val chunks = client().stream(config(server), request).toList()
            assertEquals("answersecond", chunks.joinToString("") { it.content })
            assertEquals("answer", chunks.first().content)
        }
    }

    @Test fun contradictoryFunctionSnapshotsNeverExposeCalls() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val final = function("a")
            val contradictory = function("a", """{\"query\":\"other\"}""")
            for (stream in listOf(
                sse(done(0, contradictory), terminal(output = final)),
                sse(argsDelta(0, "a", """{\"wrong\":"""), terminal(output = final)),
            )) {
                server.enqueue(stream)
                val chunks = mutableListOf<LlmChunk>()
                val result = runCatching { client().stream(config(server), request).toList(chunks) }
                assertTrue(result.exceptionOrNull() is LlmException.Protocol)
                assertTrue(chunks.none { it.toolCalls.isNotEmpty() || it.responseContext != null })
            }
        }
    }

    @Test fun cancellationReleasesConnectionWhileWaitingForHeadersAndDuringSseReads() = runBlocking {
        for ((streaming, beforeHeaders) in listOf(false to true, true to true, true to false)) {
            val cancelled = CompletableDeferred<Unit>()
            val released = CompletableDeferred<Unit>()
            val received = CompletableDeferred<Unit>()
            val continueBody = CountDownLatch(1)
            val listener = object : EventListener() {
                override fun canceled(call: Call) { cancelled.complete(Unit) }
                override fun connectionReleased(call: Call, connection: Connection) { released.complete(Unit) }
            }
            MockWebServer().use { server ->
                server.start()
                val first = "data: ${textDelta("partial")}\n\n"
                val response = MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
                if (beforeHeaders) response.body(first).headersDelay(10, TimeUnit.SECONDS)
                else response.body(object : MockResponseBody {
                    override val contentLength = 2L * first.toByteArray().size
                    override fun writeTo(sink: BufferedSink) {
                        sink.writeUtf8(first).flush()
                        if (continueBody.await(10, TimeUnit.SECONDS)) sink.writeUtf8(first)
                    }
                })
                server.enqueue(response.build())

                val client = client(OkHttpClient.Builder().eventListener(listener).build())
                val config = config(server)
                val job = launch {
                    if (streaming) client.stream(config, request).collect { if (it.content.isNotEmpty()) received.complete(Unit) }
                    else client.complete(config, request)
                }
                try {
                    withTimeout(5_000) {
                        withContext(Dispatchers.IO) { server.nextRequest() }
                        if (!beforeHeaders) received.await()
                        job.cancelAndJoin()
                        cancelled.await()
                        released.await()
                    }
                    assertTrue(job.isCancelled)
                    assertEquals(1, server.requestCount)
                } finally {
                    continueBody.countDown()
                    job.cancel()
                }
            }
        }
    }

    @Test fun bothModesSendExactlyOnePostFor503429AndRedirects() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            for (stream in listOf(false, true)) for (status in listOf(503, 429, 307)) {
                val before = server.requestCount
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse =
                        if (server.requestCount == before + 1) MockResponse.Builder().code(status)
                            .addHeader("Retry-After", "0").addHeader("Location", server.url("/redirect"))
                            .body("private upstream detail").build()
                        else MockResponse(code = 400)
                }
                val failure = runCatching {
                    if (stream) client.stream(config(server), request).toList()
                    else client.complete(config(server), request)
                }.exceptionOrNull() as LlmException.Http
                assertEquals(status, failure.statusCode)
                assertEquals(0L, failure.retryAfterSeconds)
                assertFalse(failure.toString().contains("private upstream detail"))
                assertEquals(before + 1, server.requestCount)
                assertEquals("POST", server.nextRequest().method)
            }
        }
    }

    @Test fun enforcesSharedResponseAndEventLimitsAndOverallTimeout() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            server.enqueue(json("x".repeat(8 * 1024 * 1024 + 1)))
            assertTrue(runCatching { client.complete(config(server), request) }.exceptionOrNull() is LlmException.Protocol)
            server.enqueue(sse("x".repeat(1024 * 1024 + 1)))
            assertTrue(runCatching { client.stream(config(server), request).toList() }.exceptionOrNull() is LlmException.Protocol)
            server.enqueue(MockResponse.Builder().headersDelay(1, TimeUnit.SECONDS).build())
            val short = config(server, timeouts = LlmTimeouts(callMillis = 100))
            assertTrue(runCatching { client.stream(short, request).toList() }.exceptionOrNull() is LlmException.Timeout)
            assertEquals(3, server.requestCount)
        }
    }

    private fun client(http: OkHttpClient = OkHttpClient()): ProtocolLlmClient {
        val transport = LlmTransport(http, Dispatchers.IO)
        return ProtocolLlmClient(
            OpenAiCompatibleClient(transport), OpenAiResponsesClient(transport),
            AnthropicMessagesClient(transport), GeminiGenerateContentClient(transport),
        )
    }

    private fun config(
        server: MockWebServer,
        effort: LlmReasoningEffort? = null,
        model: String = "custom-model",
        timeouts: LlmTimeouts = LlmTimeouts(),
    ) = LlmConfig(server.url("/gateway/v1/").toString(), "mock-api-key", model, timeouts, LlmProtocol.OPENAI_RESPONSES, effort)

    private fun response(status: String = "completed", output: String = "") =
        """{"id":"resp_probe","model":"custom-model","status":"$status","output":[$output],"usage":$usage}"""

    private fun terminal(status: String = "completed", output: String = "") =
        """{"type":"response.$status","response":${response(status, output)}}"""

    private fun textDelta(text: String, index: Int = 0) =
        """{"type":"response.output_text.delta","item_id":"msg_probe","output_index":$index,"content_index":0,"delta":"$text"}"""

    private fun summaryDelta(text: String, id: String = "c") =
        """{"type":"response.reasoning_summary_text.delta","item_id":"rs_$id","output_index":0,"summary_index":0,"delta":"$text"}"""

    private fun argsDelta(index: Int, id: String, fragment: String) =
        """{"type":"response.function_call_arguments.delta","output_index":$index,"item_id":"fc_$id","delta":"$fragment"}"""

    private fun function(id: String, args: String = """{\"query\":\"$id\"}""", status: String = "completed") =
        """{"type":"function_call","id":"fc_$id","call_id":"call_$id","name":"search_models","arguments":"$args","status":"$status"}"""

    private fun reasoning(id: String, text: String, encrypted: Boolean = true): String {
        val summary = if (text.isEmpty()) "" else """{"type":"summary_text","text":"$text"}"""
        val ciphertext = if (encrypted) ""","encrypted_content":"opaque-$id"""" else ""
        return """{"type":"reasoning","id":"rs_$id","summary":[$summary]$ciphertext}"""
    }

    private fun added(index: Int, item: String) = itemEvent("added", index, item)
    private fun done(index: Int, item: String) = itemEvent("done", index, item)
    private fun itemEvent(type: String, index: Int, item: String) =
        """{"type":"response.output_item.$type","output_index":$index,"item":$item}"""

    private fun sse(vararg events: String) = MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
        .body(events.joinToString("") { "data: $it\n\n" }).build()

    private fun json(body: String) = MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()

    private fun MockWebServer.nextRequest() = requireNotNull(takeRequest(3, TimeUnit.SECONDS))
    private fun RecordedRequest.jsonBody() = Json.parseToJsonElement(requireNotNull(body).utf8()).jsonObject
    private fun JsonObject.input() = getValue("input").jsonArray.map { it.jsonObject }
    private fun itemId(item: JsonObject) = ((item["id"] ?: item["call_id"]) as? JsonPrimitive)?.content

    private companion object {
        const val answer = """{"type":"message","id":"msg_probe","role":"assistant","status":"completed","content":[{"type":"output_text","text":"answer","annotations":[]}]}"""
        const val usage = """{"input_tokens":10,"input_tokens_details":{"cached_tokens":3},"output_tokens":6,"output_tokens_details":{"reasoning_tokens":2},"total_tokens":16}"""
    }
}
