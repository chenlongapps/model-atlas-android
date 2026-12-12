package io.github.chenlongapps.modelatlas.ai.gemini

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmReasoningEffort
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmTimeouts
import io.github.chenlongapps.modelatlas.ai.LlmToolDefinition
import io.github.chenlongapps.modelatlas.ai.LlmUsage
import io.github.chenlongapps.modelatlas.ai.ProtocolLlmClient
import io.github.chenlongapps.modelatlas.ai.anthropic.AnthropicMessagesClient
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
import java.util.concurrent.CountDownLatch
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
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

class GeminiGenerateContentClientTest {
    private val request = LlmRequest(listOf(
        LlmMessage(LlmRole.SYSTEM, "system prompt"), LlmMessage(LlmRole.USER, "find models"),
    ), maxOutputTokens = 4096)

    @Test fun bothMethodsUseHeaderAuthenticationAndOmitDefaultThinkingConfig() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            server.enqueue(sse(candidate("""{"text":"thought","thought":true}"""),
                candidate("""{"text":"an"}"""), candidate("""{"text":"swer"},$signatureOnly""", "STOP", usage)))
            val chunks = client.stream(config(server, "models/gemini-3-pro-preview", effort = LlmReasoningEffort.HIGH), request).toList()
            assertEquals("answer", chunks.joinToString("") { it.content })
            assertEquals("thought", chunks.joinToString("") { it.reasoning })
            assertEquals(LlmUsage(10, 4, 16, 3, 2, toolUseInputTokens = 1), chunks.single { it.usage != null }.usage)
            assertEquals(Json.parseToJsonElement(signatureOnly), chunks.last().responseContext?.items?.last())
            val streaming = server.nextRequest()
            assertEquals("/gateway/v1beta/models/gemini-3-pro-preview:streamGenerateContent", streaming.url.encodedPath)
            assertEquals("alt=sse", streaming.url.encodedQuery)
            assertEquals("test-key", streaming.headers["x-goog-api-key"])
            assertNull(streaming.headers["Authorization"])
            val streamBody = streaming.json()
            assertEquals(Json.parseToJsonElement("""{"parts":[{"text":"system prompt"}]}"""), streamBody["systemInstruction"])
            val generation = streamBody.getValue("generationConfig").jsonObject
            assertEquals(JsonPrimitive(4096), generation["maxOutputTokens"])
            assertEquals(Json.parseToJsonElement("""{"includeThoughts":true,"thinkingLevel":"HIGH"}"""), generation["thinkingConfig"])

            for (model in listOf("custom-model", "gemini-3-flash-preview", "gemini-2.5-flash")) {
                server.enqueue(json(candidate(answer, "STOP")))
                val result = client.complete(config(server, model), request)
                assertEquals("answer", result.content)
                assertNull(result.usage)
                val sent = server.nextRequest()
                assertEquals("/gateway/v1beta/models/$model:generateContent", sent.url.encodedPath)
                assertEquals("test-key", sent.headers["x-goog-api-key"])
                assertNull(sent.url.query)
                assertNull(sent.json().getValue("generationConfig").jsonObject["thinkingConfig"])
            }
        }
    }

    @Test fun sendsOnlyLevelAndSummaryRequestForAlias() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val model = "models/provider/next-alias"
            val client = client()
            val levels = mapOf(
                LlmReasoningEffort.LOW to "LOW",
                LlmReasoningEffort.MEDIUM to "MEDIUM",
                LlmReasoningEffort.HIGH to "HIGH",
                LlmReasoningEffort.XHIGH to "XHIGH",
            )
            for ((effort, wireLevel) in levels) {
                server.enqueue(json(candidate(answer, "STOP")))
                client.complete(config(server, model, effort = effort), request)
                assertEquals(
                    Json.parseToJsonElement("""{"includeThoughts":true,"thinkingLevel":"$wireLevel"}"""),
                    server.nextRequest().json().getValue("generationConfig").jsonObject["thinkingConfig"],
                )
            }
            for (unsupported in listOf(LlmReasoningEffort.NONE, LlmReasoningEffort.MAX)) {
                assertThrows(IllegalArgumentException::class.java) { config(server, model, effort = unsupported) }
            }
            assertEquals(levels.size, server.requestCount)
        }
    }

    @Test fun reportsRejectedThinkingLevelFromNativeHttpError() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(400).body(
                """{"error":{"code":400,"status":"INVALID_ARGUMENT","message":"Unknown name \"thinkingLevel\""}}""",
            ).build())
            val config = config(server, "provider/alias", effort = LlmReasoningEffort.HIGH)
            assertTrue(runCatching { client().complete(config, request) }
                .exceptionOrNull() is LlmException.ThinkingRejected)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun bothMethodsEncodeNamespacedModelIdAsOneSegment() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            val config = config(server, "models/provider/Flash-1")
            server.enqueue(json(candidate(answer, "STOP")))
            server.enqueue(sse(candidate(answer, "STOP")))
            assertEquals("answer", client.complete(config, request).content)
            assertEquals("answer", client.stream(config, request).toList().joinToString("") { it.content })
            assertEquals("/gateway/v1beta/models/provider%2FFlash-1:generateContent", server.nextRequest().url.encodedPath)
            assertEquals("/gateway/v1beta/models/provider%2FFlash-1:streamGenerateContent?alt=sse",
                server.nextRequest().url.let { it.encodedPath + "?" + it.encodedQuery })
        }
    }

    @Test fun rejectsInvalidNamespacedModelIds() {
        for (id in listOf("provider/", "/model", "provider//model", "provider/../model",
            "provider%2Fmodel", "provider/model?key=x", "provider\\model")) {
            assertThrows(id, IllegalArgumentException::class.java) {
                LlmConfig("https://example.test/v1beta/", "test-key", id, protocol = LlmProtocol.GEMINI_GENERATE_CONTENT)
            }
        }
    }

    // 和 transport 使用同一调度器，让异常前发出的正文同步到达断言，避免 flowOn 取消在途元素。
    @Test fun tokenLimitRetainsVisibleTailWithoutCommittingCalls() = runBlocking(Dispatchers.IO) {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(sse(candidate("""{"text":"prefix "},""" + call("pending", signed = true)),
                candidate("""{"text":"tail"}""", "MAX_TOKENS")))
            val chunks = mutableListOf<LlmChunk>()
            val exception = runCatching { client().stream(config(server), request).toList(chunks) }.exceptionOrNull()
            assertTrue(exception is LlmException.Incomplete)
            assertEquals("prefix tail", chunks.joinToString("") { it.content })
            assertTrue(chunks.none { it.responseContext != null || it.toolCalls.isNotEmpty() })
        }
    }

    @Test fun ordinarySignedPartsAndServerIdsSurviveHistoryAndMixedResponseModes() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            val config = config(server)
            val first = call("wire:a", signed = true)
            val second = call("wire/b")
            val noId = call(null)
            val parts = """$first,$second,$noId,{"text":"preface","extension":{"raw":true}}"""
            val toolRequest = request.copy(tools = listOf(LlmToolDefinition("search_models", "Search",
                Json.parseToJsonElement("""{"type":"object","properties":{},"additionalProperties":false}""").jsonObject)))
            server.enqueue(json(candidate(parts, "STOP")))
            val result = client.complete(config, toolRequest)
            assertEquals(listOf("wire:a", "wire/b"), result.toolCalls.take(2).map { it.id })
            assertEquals("tool_calls", result.finishReason)
            val exchange = ChatExchange(listOf(
                request.messages.last(),
                LlmMessage(LlmRole.ASSISTANT, result.content, result.toolCalls, responseContext = result.responseContext),
            ) + result.toolCalls.reversed().map { LlmMessage(LlmRole.TOOL, """{"ok":true}""", toolCallId = it.id) })
            val restored = requireNotNull(decodeExchange(encodeExchange(exchange)))
            assertEquals(exchange, restored)
            val followUp = toolRequest.copy(messages = restored.messages)
            val tool = server.nextRequest().json().getValue("tools").jsonArray.single().jsonObject
                .getValue("functionDeclarations").jsonArray.single().jsonObject
            assertEquals(toolRequest.tools.single().parameters, tool["parametersJsonSchema"])

            server.enqueue(sse(candidate(answer, "STOP")))
            client.stream(config, followUp).toList()
            val turns = server.nextRequest().contents()
            assertEquals(Json.parseToJsonElement("[$parts]"), turns[1]["parts"])
            assertEquals(listOf("wire:a", "wire/b", null), receipts(turns[2]).map { (it["id"] as? JsonPrimitive)?.content })
            assertTrue(receipts(turns[2]).all { it["response"] == Json.parseToJsonElement("""{"ok":true}""") })
            assertFalse(turns[1].toString().contains(result.toolCalls.last().id))
            assertFalse(turns[2].toString().contains(result.toolCalls.last().id))
            assertTrue(receipts(turns[2]).all { it["name"] == JsonPrimitive("search_models") })

            for (different in listOf(config(server, model = "other"), config(server, root = "/other/v1beta"))) {
                server.enqueue(json(candidate(answer, "STOP")))
                client.complete(different, followUp.copy(messages = restored.messages + LlmMessage(LlmRole.USER, "continue")))
                val foreign = server.nextRequest().contents()
                assertEquals(listOf(JsonPrimitive("user"), JsonPrimitive("model"), JsonPrimitive("user")), foreign.map { it["role"] })
                assertEquals(Json.parseToJsonElement("""[{"text":"preface"}]"""), foreign[1]["parts"])
            }
        }
    }

    @Test fun streamRunsParallelAndMultipleToolBatchesWithoutMergingOrRebuildingParts() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val thinking = """{"thought":true,"text":"summary"}"""
            val first = call("wire-a", signed = true)
            val second = call("wire-b")
            val third = call("wire-c", signed = true)
            server.enqueue(sse(candidate(thinking), candidate(first), candidate(second), terminal("STOP"),
                """{"usageMetadata":$usage}"""))
            server.enqueue(sse(candidate(third, "STOP")))
            server.enqueue(sse(candidate("$answer,$signatureOnly", "STOP")))
            val events = mutableListOf<ChatEvent>()
            val completion = orchestrator().generate(config(server), emptyList(), "find models", toolsEnabled = true, onEvent = events::add)
            assertEquals("stop", completion.finishReason)
            assertEquals(listOf("wire-a", "wire-b", "wire-c"), events.filterIsInstance<ChatEvent.ToolStarted>().map { it.call.id })
            server.nextRequest()
            val secondRequest = server.nextRequest().contents()
            val thirdRequest = server.nextRequest().contents()
            assertEquals(secondRequest, thirdRequest.take(secondRequest.size))
            assertEquals(Json.parseToJsonElement("[$thinking,$first,$second]"), thirdRequest[1]["parts"])
            assertEquals(Json.parseToJsonElement("[$third]"), thirdRequest[3]["parts"])
            assertEquals(listOf(JsonPrimitive("wire-a"), JsonPrimitive("wire-b")), receipts(thirdRequest[2]).map { it["id"] })
            assertEquals(JsonPrimitive("wire-c"), receipts(thirdRequest[4]).single()["id"])
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun tailUsageMergesCumulativeFieldsWithEmptyOrMissingCandidatesAndNoDoubleCounting() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            for (candidates in listOf(""" "candidates":[],""", "")) {
                server.enqueue(sse(candidate(answer, "STOP", """{"promptTokenCount":10,"candidatesTokenCount":1,"cachedContentTokenCount":3}"""),
                    """{$candidates"usageMetadata":$usage}""",
                    """{"usageMetadata":{"candidatesTokenCount":4,"thoughtsTokenCount":0}}"""))
                val chunks = client.stream(config(server), request).toList()
                val result = chunks.single { it.usage != null }
                assertEquals(LlmUsage(10, 4, 16, 3, 0, toolUseInputTokens = 1), result.usage)
                assertEquals("stop", result.finishReason)
            }
        }
    }

    @Test fun restoresAndReplaysLargeNativeOutputWithItsOriginalSignature() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val signature = "x".repeat(100_000)
            val signed = """{"text":"answer","thoughtSignature":"$signature"}"""
            server.enqueue(sse(candidate(signed, "STOP")))
            server.enqueue(sse(candidate(answer, "STOP")))
            val orchestrator = orchestrator()
            val config = config(server)
            val first = orchestrator.generate(config, emptyList(), "first", toolsEnabled = false) {}
            val restored = requireNotNull(decodeExchange(encodeExchange(first.exchange)))
            assertTrue(restored.messages.last().responseContext?.items == Json.parseToJsonElement("[$signed]"))
            orchestrator.generate(config, listOf(restored), "second", toolsEnabled = false) {}
            server.nextRequest()
            val contents = server.nextRequest().contents()
            assertEquals(Json.parseToJsonElement("""
                [{"role":"user","parts":[{"text":"first"}]},
                 {"role":"model","parts":[$signed]},
                 {"role":"user","parts":[{"text":"second"}]}]
            """.trimIndent()).jsonArray, contents)
        }
    }

    @Test fun rejectsInvalidTerminalStatesAndNeverExecutesPartialToolBatches() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val pending = candidate(call("wire-a", signed = true))
            val cases = listOf(
                listOf(pending) to LlmException.Protocol::class.java,
                listOf(pending, "{") to LlmException.Protocol::class.java,
                listOf(pending, terminal("MAX_TOKENS")) to LlmException.Incomplete::class.java,
                listOf(pending, terminal("SAFETY")) to LlmException.Terminated::class.java,
                listOf(pending, terminal("MALFORMED_FUNCTION_CALL")) to LlmException.Protocol::class.java,
                listOf(pending, terminal("PAUSE")) to LlmException.UnsupportedContinuation::class.java,
                listOf(pending, """{"candidates":[{"finishReason":"STOP","continuationToken":"private-token"}]}""") to
                    LlmException.UnsupportedContinuation::class.java,
                listOf(pending, terminal("STOP"), """{"error":{"message":"private error"}}""") to LlmException.Remote::class.java,
                listOf(pending, pending, terminal("STOP")) to LlmException.Protocol::class.java,
                listOf(candidate(call("wire-a"), "STOP")) to LlmException.Protocol::class.java,
                listOf(candidate("""{"functionCall":{"name":"search_models","willContinue":true},"thoughtSignature":"sig"}""", "STOP")) to
                    LlmException.UnsupportedContinuation::class.java,
                listOf(candidate("""{"functionCall":{"name":"search_models","partialArgs":[{}]},"thoughtSignature":"sig"}""", "STOP")) to
                    LlmException.UnsupportedContinuation::class.java,
                listOf(candidate("""{"functionCall":{"id":"wire-a","name":"search_models","args":[]}, "thoughtSignature":"sig"}""", "STOP")) to
                    LlmException.Protocol::class.java,
                listOf(candidate("""{"inlineData":{"mimeType":"image/png","data":"..."} }""", "STOP")) to
                    LlmException.UnsupportedContinuation::class.java,
                listOf("""{"promptFeedback":{"blockReason":"SAFETY"}}""") to LlmException.Terminated::class.java,
            )
            val orchestrator = orchestrator()
            for ((frames, type) in cases) {
                server.enqueue(sse(*frames.toTypedArray()))
                val events = mutableListOf<ChatEvent>()
                val error = runCatching {
                    orchestrator.generate(config(server), emptyList(), "find models", toolsEnabled = true, onEvent = events::add)
                }.exceptionOrNull()
                assertTrue("Expected ${type.simpleName}, got ${error?.javaClass?.simpleName}", type.isInstance(error))
                assertFalse(error.toString().contains("private"))
                assertTrue(events.none { it is ChatEvent.ToolStarted })
            }
            assertEquals(cases.size, server.requestCount)
        }
    }

    // 和 transport 使用同一调度器，让异常前发出的正文同步到达断言，避免 flowOn 取消在途元素。
    @Test fun validatesTerminationEachTimeAndRejectsPartialTrailingUsageEvents() = runBlocking(Dispatchers.IO) {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            val flow = client.stream(config(server), request)
            server.enqueue(sse(candidate(answer, "STOP")))
            server.enqueue(sse(candidate(answer)))
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
                .body("data: ${candidate(answer, "STOP")}\n\ndata: {\"usageMetadata\":$usage}\n").build())
            assertEquals("stop", flow.toList().last().finishReason)
            repeat(2) {
                val partial = mutableListOf<LlmChunk>()
                assertTrue(runCatching { flow.toList(partial) }.exceptionOrNull() is LlmException.Protocol)
                assertEquals("answer", partial.joinToString("") { it.content })
                assertTrue(partial.none { it.finishReason != null || it.usage != null || it.responseContext != null })
            }
        }
    }

    @Test fun cancellationStopsConnectionBeforeHeadersAndWhileAwaitingTail() = runBlocking {
        for ((stream, beforeHeaders) in listOf(false to true, true to true, true to false)) {
            MockWebServer().use { server ->
                server.start()
                val cancelled = CompletableDeferred<Unit>()
                val released = CompletableDeferred<Unit>()
                val visible = CompletableDeferred<Unit>()
                val canClose = CountDownLatch(1)
                val http = OkHttpClient.Builder().eventListener(object : EventListener() {
                    override fun canceled(call: Call) { cancelled.complete(Unit) }
                    override fun connectionReleased(call: Call, connection: Connection) { released.complete(Unit) }
                }).build()
                val client = client(http)
                val probe = "data: ${candidate(answer, "STOP")}\n\n"
                val fixture = MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
                if (beforeHeaders) fixture.body(probe).headersDelay(2, TimeUnit.SECONDS)
                else fixture.body(object : MockResponseBody {
                    override val contentLength: Long = 2L * probe.toByteArray().size
                    override fun writeTo(sink: BufferedSink) {
                        sink.writeUtf8(probe).flush()
                        if (canClose.await(5, TimeUnit.SECONDS)) sink.writeUtf8(probe)
                    }
                })
                server.enqueue(fixture.build())
                val job = launch {
                    if (stream) client.stream(config(server), request).collect { if (it.content.isNotEmpty()) visible.complete(Unit) }
                    else client.complete(config(server), request)
                }
                try {
                    withTimeout(3_000) {
                        withContext(Dispatchers.IO) { server.nextRequest() }
                        if (!beforeHeaders) visible.await()
                        job.cancelAndJoin()
                        cancelled.await()
                        released.await()
                    }
                    assertTrue(job.isCancelled)
                    assertEquals(1, server.requestCount)
                } finally {
                    canClose.countDown()
                    job.cancel()
                }
            }
        }
    }

    @Test fun bothModesNeverReplayAndUseSharedDurationAndSizeLimits() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            val config = config(server)
            for (stream in listOf(false, true)) for (status in listOf(503, 429, 307)) {
                val before = server.requestCount
                server.enqueue(MockResponse.Builder().code(status)
                    .addHeader("Retry-After", "0").addHeader("Location", server.url("/redirect"))
                    .body("sensitive content").build())
                val error = runCatching {
                    if (stream) client.stream(config, request).toList() else client.complete(config, request)
                }.exceptionOrNull() as LlmException.Http
                assertEquals(status, error.statusCode)
                assertEquals(before + 1, server.requestCount)
                assertFalse(error.toString().contains("sensitive content"))
                assertEquals("POST", server.nextRequest().method)
            }
            server.enqueue(json("x".repeat(8 * 1024 * 1024 + 1)))
            assertTrue(runCatching { client.complete(config, request) }.exceptionOrNull() is LlmException.Protocol)
            server.enqueue(sse("x".repeat(1024 * 1024 + 1)))
            assertTrue(runCatching { client.stream(config, request).toList() }.exceptionOrNull() is LlmException.Protocol)
            server.enqueue(MockResponse.Builder().headersDelay(1, TimeUnit.SECONDS).build())
            val short = config(server, timeouts = LlmTimeouts(callMillis = 100))
            assertTrue(runCatching { client.stream(short, request).toList() }.exceptionOrNull() is LlmException.Timeout)
            assertEquals(9, server.requestCount)
        }
    }

    private fun orchestrator() = ChatOrchestrator(client(), catalogExecutor(FakeToolCatalog()), Clock.systemUTC())

    private fun client(http: OkHttpClient = OkHttpClient()): ProtocolLlmClient {
        val transport = LlmTransport(http, Dispatchers.IO)
        return ProtocolLlmClient(
            OpenAiCompatibleClient(transport), OpenAiResponsesClient(transport),
            AnthropicMessagesClient(transport), GeminiGenerateContentClient(transport),
        )
    }

    private fun config(
        server: MockWebServer,
        model: String = "gemini-3-flash-preview",
        effort: LlmReasoningEffort? = null,
        root: String = "/gateway/v1beta",
        timeouts: LlmTimeouts = LlmTimeouts(),
    ) = LlmConfig(server.url(root).toString(), "test-key", model, timeouts, LlmProtocol.GEMINI_GENERATE_CONTENT, effort)

    private fun call(id: String?, signed: Boolean = false): String {
        val identity = id?.let { """"id":"$it",""" }.orEmpty()
        val signature = if (signed) ""","thoughtSignature":"opaque-$id"""" else ""
        return """{"functionCall":{$identity"name":"search_models","args":{"query":"DeepSeek"}}$signature}"""
    }

    private fun candidate(parts: String, finish: String? = null, usage: String? = null): String {
        val terminal = finish?.let { ""","finishReason":"$it"""" }.orEmpty()
        val metadata = usage?.let { ""","usageMetadata":$it""" }.orEmpty()
        return """{"candidates":[{"index":0,"content":{"role":"model","parts":[$parts]}$terminal}]$metadata}"""
    }

    private fun terminal(reason: String) = """{"candidates":[{"index":0,"finishReason":"$reason"}]}"""
    private fun json(body: String) = MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()
    private fun sse(vararg frames: String) = MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
        .body(frames.joinToString("") { "data: $it\n\n" }).build()

    private fun MockWebServer.nextRequest() = requireNotNull(takeRequest(3, TimeUnit.SECONDS))
    private fun RecordedRequest.json() = Json.parseToJsonElement(requireNotNull(body).utf8()).jsonObject
    private fun RecordedRequest.contents() = json().getValue("contents").jsonArray.map { it.jsonObject }
    private fun receipts(content: JsonObject) = (content.getValue("parts") as JsonArray)
        .map { it.jsonObject.getValue("functionResponse").jsonObject }

    private companion object {
        const val usage = """{"promptTokenCount":10,"candidatesTokenCount":4,"cachedContentTokenCount":3,"thoughtsTokenCount":2,"totalTokenCount":16,"toolUsePromptTokenCount":1}"""
        const val answer = """{"text":"answer"}"""
        const val signatureOnly = """{"text":"","thoughtSignature":"opaque-final","metadata":{"keep":true}}"""
    }
}
