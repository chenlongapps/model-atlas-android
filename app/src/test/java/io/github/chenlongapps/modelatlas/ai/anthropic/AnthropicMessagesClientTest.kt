package io.github.chenlongapps.modelatlas.ai.anthropic

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmReasoningEffort
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.LlmTimeouts
import io.github.chenlongapps.modelatlas.ai.LlmUsage
import io.github.chenlongapps.modelatlas.ai.ProtocolLlmClient
import io.github.chenlongapps.modelatlas.ai.gemini.GeminiGenerateContentClient
import io.github.chenlongapps.modelatlas.ai.history.decodeExchange
import io.github.chenlongapps.modelatlas.ai.history.encodeExchange
import io.github.chenlongapps.modelatlas.ai.openai.OpenAiCompatibleClient
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatEvent
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatExchange
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatOrchestrator
import io.github.chenlongapps.modelatlas.ai.responses.OpenAiResponsesClient
import io.github.chenlongapps.modelatlas.ai.tools.FakeToolCatalog
import io.github.chenlongapps.modelatlas.ai.tools.catalogExecutor
import io.github.chenlongapps.modelatlas.ai.transport.LlmTransport
import java.time.Clock
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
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
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class AnthropicMessagesClientTest {
    private val request = LlmRequest(listOf(
        LlmMessage(LlmRole.SYSTEM, "system prompt"), LlmMessage(LlmRole.USER, "find models"),
    ))

    @Test fun normalResponsePreservesNativeBlocksAndSendsScopedHistory() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            val config = config(server)
            server.enqueue(json(message("$signed,$hidden,$answer", usage = """{"input_tokens":8,"output_tokens":2,"cache_read_input_tokens":0,"cache_creation_input_tokens":19}""")))
            val result = client.complete(config, request)
            assertEquals("answer", result.content)
            assertEquals("summary", result.reasoning)
            assertEquals(LlmUsage(8, 2, null, cachedInputTokens = 0, cacheCreationInputTokens = 19), result.usage)
            val sent = server.nextRequest()
            assertEquals("/gateway/v1/messages", sent.url.encodedPath)
            assertEquals("test-key", sent.headers["x-api-key"])
            assertEquals("2023-06-01", sent.headers["anthropic-version"])
            assertNull(sent.headers["Authorization"])
            val body = sent.json()
            assertEquals(JsonPrimitive("probe"), body["model"])
            assertEquals(JsonPrimitive("system prompt"), body["system"])
            assertEquals(JsonPrimitive(false), body["stream"])
            assertFalse(body.containsKey("thinking"))
            val assistant = LlmMessage(LlmRole.ASSISTANT, result.content, responseContext = result.responseContext)
            val exchange = ChatExchange(listOf(request.messages.last(), assistant))
            val restored = requireNotNull(decodeExchange(encodeExchange(exchange)))
            assertEquals(exchange, restored)
            val history = LlmRequest(restored.messages + LlmMessage(LlmRole.USER, "continue"))
            for (candidate in listOf(config, config(server, model = "other"), config(server, root = "/other/v1"))) {
                server.enqueue(json(message(answer)))
                client.complete(candidate, history)
                val blocks = server.nextRequest().json().getValue("messages").jsonArray[1].jsonObject.getValue("content")
                assertEquals(Json.parseToJsonElement(if (candidate === config) "[$signed,$hidden,$answer]" else "[$answer]"), blocks)
            }
        }
    }

    @Test fun failedToolsReplayWithIsErrorAndUnknownBlocksCannotBeCommitted() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            val config = config(server)
            val calls = listOf(LlmToolCall("one", "search_models", """{"query":"one"}"""))
            val context = ChatExchange(request.messages.drop(1) + listOf(
                LlmMessage(LlmRole.ASSISTANT, null, calls),
                LlmMessage(LlmRole.TOOL, """{"ok":false}""", toolCallId = "one", toolResultIsError = true),
            ))
            val restored = requireNotNull(decodeExchange(encodeExchange(context)))
            server.enqueue(json(message(answer)))
            client.complete(config, LlmRequest(restored.messages))
            val receipt = server.nextRequest().json().getValue("messages").jsonArray.last().jsonObject
                .getValue("content").jsonArray.single().jsonObject
            assertEquals(JsonPrimitive(true), receipt["is_error"])

            val unfamiliar = """{"type":"future_result","payload":{}}"""
            server.enqueue(json(message("$answer,$unfamiliar")))
            assertTrue(runCatching { client.complete(config, request) }.exceptionOrNull() is LlmException.UnsupportedContinuation)
            server.enqueue(sse(start, open(0, unfamiliar), close(0), finish("end_turn"), stop))
            val chunks = mutableListOf<LlmChunk>()
            assertTrue(runCatching { client.stream(config, request).toList(chunks) }.exceptionOrNull() is LlmException.UnsupportedContinuation)
            assertTrue(chunks.none { it.responseContext != null || it.toolCalls.isNotEmpty() })
        }
    }

    @Test fun compatibleGatewayCanReturnAndReplayUnsignedThinking() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            val config = config(server, model = "provider/reasoning-model")
            val unsigned = """{"type":"thinking","thinking":"summary"}"""
            server.enqueue(json(message("$unsigned,$answer")))
            server.enqueue(sse(start, open(0, """{"type":"thinking","thinking":""}"""),
                delta(0, """{"type":"thinking_delta","thinking":"summary"}"""), close(0),
                open(1, answer), close(1), finish("end_turn"), stop))
            val result = client.complete(config, request)
            assertEquals("summary", result.reasoning)
            val assistant = LlmMessage(LlmRole.ASSISTANT, result.content, responseContext = result.responseContext)
            val chunks = client.stream(config, request.copy(messages = request.messages + assistant +
                LlmMessage(LlmRole.USER, "continue"))).toList()
            assertEquals("summary", chunks.joinToString("") { it.reasoning })
            assertEquals("answer", chunks.joinToString("") { it.content })
            val expected = Json.parseToJsonElement("[$unsigned,$answer]")
            assertEquals(expected, chunks.last().responseContext?.items)
            server.nextRequest()
            val followUp = server.nextRequest().json().getValue("messages").jsonArray
            assertEquals(expected, followUp[1].jsonObject["content"])
        }
    }

    @Test fun reasoningEffortControlsAdaptiveThinkingAndSamplingForCustomModels() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val model = "provider/private-alias-20250929"
            val cases = listOf(
                null to null,
                LlmReasoningEffort.NONE to null,
                LlmReasoningEffort.LOW to "low",
                LlmReasoningEffort.MEDIUM to "medium",
                LlmReasoningEffort.HIGH to "high",
                LlmReasoningEffort.XHIGH to "xhigh",
                LlmReasoningEffort.MAX to "max",
            )
            val client = client()
            for ((effort, wireEffort) in cases) {
                server.enqueue(json(message(answer)))
                client.complete(config(server, model, effort), request.copy(temperature = 1.5))
                val body = server.nextRequest().json()
                val thinking = when (effort) {
                    null -> null
                    LlmReasoningEffort.NONE -> """{"type":"disabled"}"""
                    else -> """{"type":"adaptive","display":"summarized"}"""
                }
                assertEquals(thinking?.let(Json::parseToJsonElement), body["thinking"])
                assertEquals(wireEffort?.let { Json.parseToJsonElement("""{"effort":"$it"}""") }, body["output_config"])
                assertEquals(JsonPrimitive(8192), body["max_tokens"])
                assertEquals(JsonPrimitive(1.0).takeIf { wireEffort == null }, body["temperature"])
            }
        }
    }

    @Test fun reportsRejectedEffortFromNativeErrorEvent() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val error = """{"type":"error","error":{"type":"invalid_request_error","message":"output_config: Extra inputs are not permitted"}}"""
            server.enqueue(sse(error))
            val config = config(server, "provider/alias", effort = LlmReasoningEffort.HIGH)
            assertTrue(runCatching { client().stream(config, request).toList() }
                .exceptionOrNull() is LlmException.ThinkingRejected)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun streamingParallelAndMultiroundToolsPreserveSignedAndHiddenBlocksInOrder() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(sse(
                start, open(0, """{"type":"thinking","thinking":"","signature":""}"""),
                delta(0, """{"type":"thinking_delta","thinking":"summary"}"""),
                delta(0, """{"type":"signature_delta","signature":"sig"}"""),
                delta(0, """{"type":"signature_delta","signature":"-one"}"""), close(0),
                open(1, """{"type":"thinking","thinking":"","signature":"sig-two"}"""), close(1),
                open(2, hidden), close(2),
                *tool(3, "one"), *tool(4, "two"), finish("tool_use"), stop,
            ))
            server.enqueue(sse(start, *tool(0, "three"), finish("tool_use"), stop))
            server.enqueue(sse(start, open(0, """{"type":"text","text":""}"""),
                delta(0, """{"type":"text_delta","text":"answer"}"""), close(0), finish("end_turn"), stop))
            val events = mutableListOf<ChatEvent>()
            val completion = ChatOrchestrator(client(), catalogExecutor(FakeToolCatalog()), Clock.systemUTC()).generate(
                config(server, effort = LlmReasoningEffort.HIGH), emptyList(), "find models", toolsEnabled = true, onEvent = events::add,
            )
            val restored = requireNotNull(decodeExchange(encodeExchange(completion.exchange)))
            assertEquals(completion.exchange, restored)
            assertEquals(listOf("one", "two", "three"), events.filterIsInstance<ChatEvent.ToolStarted>().map { it.call.id })
            val requests = List(3) { server.nextRequest().json() }
            for (body in requests) {
                assertEquals(Json.parseToJsonElement("""{"type":"adaptive","display":"summarized"}"""), body["thinking"])
                assertEquals(Json.parseToJsonElement("""{"effort":"high"}"""), body["output_config"])
            }
            val (first, secondRequest, thirdRequest) = requests
            assertEquals(JsonPrimitive(true), first["stream"])
            assertTrue(first.getValue("tools").jsonArray.first().jsonObject.containsKey("input_schema"))
            val second = secondRequest.getValue("messages").jsonArray
            val third = thirdRequest.getValue("messages").jsonArray
            assertEquals(second, third.take(second.size))
            assertEquals(Json.parseToJsonElement(
                """[$signed,{"type":"thinking","thinking":"","signature":"sig-two"},$hidden,${call("one")},${call("two")}]""",
            ), second[1].jsonObject["content"])
            assertEquals(listOf("one", "two"), receiptIds(second[2].jsonObject))
            assertEquals(listOf("three"), receiptIds(third[4].jsonObject))
        }
    }

    @Test fun streamingUsageUsesCumulativeSnapshotsAndWaitsForACompleteStopOnEveryCollection() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val frames = arrayOf(start, open(0, answer), close(0), finish("end_turn"),
                """{"type":"message_delta","delta":{},"usage":{"output_tokens":12,"cache_read_input_tokens":0}}""")
            server.enqueue(sse(*frames, stop))
            server.enqueue(sse(*frames))
            val flow = client().stream(config(server), request)
            val chunks = flow.toList()
            assertEquals("answer", chunks.joinToString("") { it.content })
            assertEquals(LlmUsage(8, 12, null, 0, cacheCreationInputTokens = 6), chunks.single { it.usage != null }.usage)
            val partial = mutableListOf<LlmChunk>()
            assertTrue(runCatching { flow.toList(partial) }.exceptionOrNull() is LlmException.Protocol)
            assertTrue(partial.none { it.responseContext != null || it.usage != null || it.finishReason != null })
        }
    }

    @Test fun incompleteOrInvalidBatchesNeverExecuteTools() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val orchestrator = ChatOrchestrator(client(), catalogExecutor(FakeToolCatalog()), Clock.systemUTC())
            val baseline = listOf(start, *tool(0, "one"), finish("tool_use"))
            val cases = listOf(
                sse(*baseline.toTypedArray()),
                sse(*baseline.toTypedArray(), """{"type":"message_stop"}""", stopName = "ping"),
                sse(start, *tool(0, "one"), *tool(1, "one"), finish("tool_use"), stop),
                sse(start, *tool(0, "one"), finish("end_turn"), stop),
                sse(start, *tool(0, "one").dropLast(1).toTypedArray(), finish("tool_use"), stop),
                sse(start, open(0, call("one", "{}")), delta(0, """{"type":"input_json_delta","partial_json":"{"}"""),
                    close(0), finish("tool_use"), stop),
                sse(start, open(0, """{"type":"thinking","thinking":"summary","signature":""}"""), close(0),
                    *tool(1, "one"), finish("tool_use"), stop),
            )
            for (fixture in cases) {
                server.enqueue(fixture)
                val events = mutableListOf<ChatEvent>()
                val config = config(server, model = "claude-sonnet-4-5")
                val failure = runCatching { orchestrator.generate(config, emptyList(), "find models", toolsEnabled = true, onEvent = events::add) }
                assertTrue(failure.exceptionOrNull() is LlmException.Protocol)
                assertTrue(events.none { it is ChatEvent.ToolStarted })
            }
            assertEquals(cases.size, server.requestCount)
        }
    }

    @Test fun rejectsUnsupportedTruncatedAndRemoteTerminalResponses() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val cases = listOf(
                "pause_turn" to LlmException.UnsupportedContinuation::class.java,
                "max_tokens" to LlmException.Incomplete::class.java,
                "model_context_window_exceeded" to LlmException.ContextExceeded::class.java,
                "refusal" to LlmException.Terminated::class.java,
            )
            val client = client()
            for ((reason, kind) in cases) {
                server.enqueue(json(message(answer, reason)))
                server.enqueue(sse(start, open(0, answer), close(0), finish(reason), stop))
                assertTrue(kind.isInstance(runCatching { client.complete(config(server), request) }.exceptionOrNull()))
                assertTrue(kind.isInstance(runCatching { client.stream(config(server), request).toList() }.exceptionOrNull()))
            }
            server.enqueue(sse(start, """{"type":"error","error":{"message":"sensitive detail"}}"""))
            val error = runCatching { client.stream(config(server), request).toList() }.exceptionOrNull()
            assertTrue(error is LlmException.Remote)
            assertFalse(error.toString().contains("sensitive detail"))
        }
    }

    @Test fun waitingForSseHeadersCanBeCancelledAndCallTimeoutIsEnforced() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val cancelled = CompletableDeferred<Unit>()
            val client = client(OkHttpClient.Builder().eventListener(object : EventListener() {
                override fun canceled(call: Call) { cancelled.complete(Unit) }
            }).build())
            val slow = MockResponse.Builder().headersDelay(2, TimeUnit.SECONDS).build()
            server.enqueue(slow)
            val job = launch { client.stream(config(server), request).toList() }
            withTimeout(1500) {
                withContext(Dispatchers.IO) { server.nextRequest() }
                job.cancelAndJoin()
                cancelled.await()
            }
            server.enqueue(slow)
            val short = config(server, timeouts = LlmTimeouts(callMillis = 100))
            assertTrue(runCatching { client.stream(short, request).toList() }.exceptionOrNull() is LlmException.Timeout)
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun neitherRequestModeReplaysPostOnFollowUpStatuses() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            for (streaming in listOf(false, true)) for (status in listOf(503, 429, 307)) {
                val before = server.requestCount
                server.enqueue(MockResponse.Builder().code(status).addHeader("Retry-After", "0")
                    .addHeader("Location", server.url("/other")).build())
                server.enqueue(MockResponse(code = 599))
                val client = client()
                val failure = runCatching {
                    if (streaming) client.stream(config(server), request).toList() else client.complete(config(server), request)
                }.exceptionOrNull() as LlmException.Http
                assertEquals(status, failure.statusCode)
                assertEquals(before + 1, server.requestCount)
                assertEquals("POST", server.nextRequest().method)
                // 消费备用响应，为下一次测试保持队列同步。
                assertEquals(599, (runCatching { client.complete(config(server), request) }.exceptionOrNull() as LlmException.Http).statusCode)
                server.nextRequest()
            }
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
        model: String = "probe",
        effort: LlmReasoningEffort? = null,
        root: String = "/gateway/v1",
        timeouts: LlmTimeouts = LlmTimeouts(),
    ) = LlmConfig(server.url(root).toString(), "test-key", model, timeouts, LlmProtocol.ANTHROPIC_MESSAGES, effort)

    private fun receiptIds(turn: JsonObject) = turn.getValue("content").jsonArray
        .map { (it.jsonObject["tool_use_id"] as JsonPrimitive).content }

    private fun message(content: String, reason: String = "end_turn", usage: String = "null") =
        """{"type":"message","role":"assistant","id":"msg","model":"probe","content":[$content],"stop_reason":"$reason","usage":$usage}"""

    private fun open(index: Int, block: String) = """{"type":"content_block_start","index":$index,"content_block":$block}"""
    private fun delta(index: Int, delta: String) = """{"type":"content_block_delta","index":$index,"delta":$delta}"""
    private fun close(index: Int) = """{"type":"content_block_stop","index":$index}"""
    private fun finish(reason: String) = """{"type":"message_delta","delta":{"stop_reason":"$reason"},"usage":{"output_tokens":9}}"""
    private fun call(id: String, input: String = """{"query":"DeepSeek"}""") =
        """{"type":"tool_use","id":"$id","name":"search_models","input":$input}"""

    private fun tool(index: Int, id: String) = arrayOf(
        open(index, call(id, "{}")),
        delta(index, """{"type":"input_json_delta","partial_json":"{\"query\":"}"""),
        delta(index, """{"type":"input_json_delta","partial_json":"\"DeepSeek\"}"}"""),
        close(index),
    )

    private fun sse(vararg frames: String, stopName: String = "message_stop") = MockResponse.Builder()
        .addHeader("Content-Type", "text/event-stream")
        .body(frames.joinToString("") { raw ->
            val type = (Json.parseToJsonElement(raw).jsonObject["type"] as JsonPrimitive).content
            "event: ${if (type == "message_stop") stopName else type}\ndata: $raw\n\n"
        }).build()

    private fun json(body: String) = MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()
    private fun MockWebServer.nextRequest() = requireNotNull(takeRequest(3, TimeUnit.SECONDS))
    private fun RecordedRequest.json() = Json.parseToJsonElement(requireNotNull(body).utf8()).jsonObject

    private companion object {
        const val start = """{"type":"message_start","message":{"type":"message","role":"assistant","id":"msg","model":"probe","content":[],"usage":{"input_tokens":8,"output_tokens":1,"cache_creation_input_tokens":6}}}"""
        const val stop = """{"type":"message_stop"}"""
        const val answer = """{"type":"text","text":"answer"}"""
        const val signed = """{"type":"thinking","thinking":"summary","signature":"sig-one"}"""
        const val hidden = """{"type":"redacted_thinking","data":"opaque","extension":"keep"}"""
    }
}
