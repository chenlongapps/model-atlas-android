package io.github.chenlongapps.modelatlas.ai.koog

import ai.koog.http.client.ktor.KtorKoogHttpClient
import ai.koog.prompt.Prompt
import ai.koog.prompt.executor.clients.LLMClientException
import ai.koog.prompt.executor.clients.google.GoogleClientSettings
import ai.koog.prompt.executor.clients.google.GoogleLLMClient
import ai.koog.prompt.executor.clients.google.GoogleParams
import ai.koog.prompt.executor.clients.google.models.GoogleThinkingConfig
import ai.koog.prompt.executor.clients.google.models.GoogleThinkingLevel
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.RequestMetaInfo
import ai.koog.prompt.streaming.IncompleteStreamException
import ai.koog.prompt.streaming.StreamFrame
import ai.koog.prompt.streaming.toMessageResponse
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KoogGeminiCompatibilityTest {
    @Test
    fun streamsTextVisibleThoughtsAndTokenBreakdownWithOptionalThinking() = runBlocking {
        withKoogTransport { server, factory ->
            server.enqueue(sseResponse(
                candidate("""{"text":"visible thought","thought":true}"""),
                text("ans"),
                text("wer", finishReason = "STOP", tokenUsage = usage),
            ))
            server.enqueue(jsonResponse(text("answer", finishReason = "STOP", tokenUsage = usage)))
            server.enqueue(jsonResponse(text("answer", finishReason = "STOP")))
            client(server, factory).use { client ->
                val thinking = GoogleThinkingConfig(includeThoughts = true, thinkingLevel = GoogleThinkingLevel.HIGH)
                val frames = client.executeStreaming(prompt(thinking), model, emptyList()).toList()
                assertEquals("visible thought", frames.filterIsInstance<StreamFrame.ReasoningDelta>().single().text)
                assertEquals("answer", frames.streamedText())
                val end = frames.filterIsInstance<StreamFrame.End>().single()
                assertEquals("STOP", end.finishReason)
                assertEquals(10, end.metaInfo.inputTokensCount)
                assertEquals(4, end.metaInfo.outputTokensCount)
                assertEquals(16, end.metaInfo.totalTokensCount)
                val tokenDetails = requireNotNull(end.metaInfo.metadata)
                assertEquals(2, tokenDetails.getValue("thoughtsTokenCount").jsonPrimitive.int)
                assertEquals(3, tokenDetails.getValue("cachedContentTokenCount").jsonPrimitive.int)

                val ordinary = client.execute(
                    prompt(GoogleThinkingConfig(thinkingBudget = 0)),
                    model.copy(id = "gemini-2.5-flash"), emptyList(),
                )
                assertEquals("answer", ordinary.parts.filterIsInstance<MessagePart.Text>().single().text)
                assertEquals(16, ordinary.metaInfo.totalTokensCount)
                val withoutUsage = client.execute(prompt(), model, emptyList())
                assertNull(withoutUsage.metaInfo.totalTokensCount)
            }
            val streaming = server.nextRequest()
            assertEquals("POST", streaming.method)
            assertEquals("/gateway/v1beta/models/${model.id}:streamGenerateContent", streaming.url.encodedPath)
            assertEquals("sse", streaming.url.queryParameter("alt"))
            assertEquals("mock-api-key", streaming.url.queryParameter("key"))
            val config = streaming.jsonBody().getValue("generationConfig").jsonObject
            assertEquals(4096, config.getValue("maxOutputTokens").jsonPrimitive.int)
            val high = config.getValue("thinkingConfig").jsonObject
            assertEquals("high", high.string("thinkingLevel"))
            assertEquals("true", high.string("includeThoughts"))
            assertFalse(high.containsKey("thinkingBudget"))
            val ordinary = server.nextRequest()
            assertEquals("/gateway/v1beta/models/gemini-2.5-flash:generateContent", ordinary.url.encodedPath)
            val budget = ordinary.jsonBody().getValue("generationConfig").jsonObject.getValue("thinkingConfig").jsonObject
            assertEquals(0, budget.getValue("thinkingBudget").jsonPrimitive.int)
            assertFalse(budget.containsKey("thinkingLevel"))
            val defaults = server.nextRequest().jsonBody().getValue("generationConfig").jsonObject
            assertFalse(defaults.containsKey("thinkingConfig"))
        }
    }

    @Test
    fun returnsTwoBatchesButReplacesStreamingThoughtSignaturesInToolHistory() = runBlocking {
        withKoogTransport { server, factory ->
            server.enqueue(toolStream("a", "b"))
            server.enqueue(toolStream("c"))
            server.enqueue(sseResponse(text("answer", finishReason = "STOP")))
            client(server, factory).use { client ->
                var request = prompt(GoogleThinkingConfig(thinkingLevel = GoogleThinkingLevel.LOW))
                for (ids in listOf(listOf("a", "b"), listOf("c"))) {
                    val frames = client.executeStreaming(request, model, lookupTools).toList()
                    val calls = frames.filterIsInstance<StreamFrame.ToolCallComplete>()
                    assertEquals(ids.map { "wire-$it" }, calls.map { it.id })
                    assertEquals(ids, calls.map { it.contentJson.string("query") })
                    assertTrue(frames.filterIsInstance<StreamFrame.ReasoningComplete>().none { it.encrypted != null })
                    request = request.withToolResults(frames.toMessageResponse())
                }
                assertEquals("answer", client.executeStreaming(request, model, emptyList()).toList().streamedText())
            }
            val tool = server.nextRequest().jsonBody().getValue("tools").jsonArray.single().jsonObject
                .getValue("functionDeclarations").jsonArray.single().jsonObject
            assertEquals("lookup", tool.string("name"))
            val second = server.nextRequest().jsonBody().getValue("contents").jsonArray.map { it.jsonObject }
            val third = server.nextRequest().jsonBody().getValue("contents").jsonArray.map { it.jsonObject }
            assertEquals(listOf("user", "model", "user", "model", "user"), third.map { it.string("role") })
            checkToolRound(second[1], second[2], listOf("a", "b"), listOf(fallback, fallback))
            checkToolRound(third[1], third[2], listOf("a", "b"), listOf(fallback, fallback))
            checkToolRound(third[3], third[4], listOf("c"), listOf(fallback))
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun ordinaryResponsePreservesSignedToolCallButAddsFallbackToUnsignedParallelCall() = runBlocking {
        withKoogTransport { server, factory ->
            server.enqueue(jsonResponse(candidate("${call("a", signed = true)},${call("b", signed = false)}", "STOP")))
            server.enqueue(jsonResponse(text("answer", finishReason = "STOP")))
            client(server, factory).use { client ->
                val initial = prompt()
                val response = client.execute(initial, model, lookupTools)
                assertEquals("opaque-a", response.parts.filterIsInstance<MessagePart.Reasoning>().single().encrypted)
                assertNotEquals("wire-a", response.parts.filterIsInstance<MessagePart.Tool.Call>().first().id)
                client.execute(initial.withToolResults(response), model, lookupTools)
            }
            server.nextRequest()
            val contents = server.nextRequest().jsonBody().getValue("contents").jsonArray.map { it.jsonObject }
            checkToolRound(contents[1], contents[2], listOf("a", "b"), listOf("opaque-a", fallback))
        }
    }

    @Test
    fun freshTruncatedAndErroredStreamsFailButSafetyFinishIsExposed() = runBlocking {
        withKoogTransport { server, factory ->
            client(server, factory).use { client ->
                for (event in listOf(null, """{"error":{"code":500,"message":"fixture failure","status":"INTERNAL"}}""", "{")) {
                    server.enqueue(sseResponse(*listOfNotNull(text("partial"), event).toTypedArray()))
                    val frames = mutableListOf<StreamFrame>()
                    val failure = runCatching {
                        client.executeStreaming(prompt(), model, emptyList()).toList(frames)
                    }.exceptionOrNull()
                    if (event == null) assertTrue(failure is IncompleteStreamException)
                    else assertTrue(failure is LLMClientException)
                    if (event == null) assertEquals("partial", frames.streamedText())
                    assertTrue(frames.none { it is StreamFrame.End })
                }
                server.enqueue(sseResponse(text("partial"), """{"candidates":[{"index":0,"finishReason":"SAFETY"}]}"""))
                val frames = client.executeStreaming(prompt(), model, emptyList()).toList()
                assertEquals("SAFETY", frames.filterIsInstance<StreamFrame.End>().single().finishReason)
            }
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun lateUsageIsDroppedWithEmptyCandidatesAndFailsWithMissingCandidates() = runBlocking {
        withKoogTransport { server, factory ->
            val finished = text("answer", finishReason = "STOP")
            server.enqueue(sseResponse(finished, """{"candidates":[],"usageMetadata":$usage}"""))
            server.enqueue(sseResponse(finished, """{"usageMetadata":$usage}"""))
            client(server, factory).use { client ->
                val end = client.executeStreaming(prompt(), model, emptyList()).toList()
                    .filterIsInstance<StreamFrame.End>().single()
                assertEquals("STOP", end.finishReason)
                assertNull(end.metaInfo.totalTokensCount)
                val failure = runCatching {
                    client.executeStreaming(prompt(), model, emptyList()).toList()
                }.exceptionOrNull()
                assertTrue(failure is LLMClientException)
            }
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun recollectingCompletedFlowAcceptsTruncatedSecondResponse() = runBlocking {
        withKoogTransport { server, factory ->
            server.enqueue(sseResponse(text("first", finishReason = "STOP")))
            server.enqueue(sseResponse(text("partial")))
            client(server, factory).use { client ->
                val flow = client.executeStreaming(prompt(), model, emptyList())
                assertEquals(1, flow.toList().count { it is StreamFrame.End })
                val second = flow.toList()
                assertEquals("partial", second.streamedText())
                assertTrue(second.none { it is StreamFrame.End })
            }
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun stopsCollectorButLeavesStreamingCallWaitingForHeaders() = runBlocking {
        checkCancellation(::client, prompt(), model, text("partial"))
    }

    @Test
    fun connectionRetryFlagAllows503ReplayButOneShotPreventsFollowUps() = runBlocking {
        withKoogTransport { server, factory ->
            server.enqueue(MockResponse.Builder().code(503).addHeader("Retry-After", "0").build())
            server.enqueue(jsonResponse(text("answer", finishReason = "STOP")))
            client(server, factory).use { it.execute(prompt(), model, emptyList()) }
            assertEquals(2, server.requestCount)
            assertEquals(server.nextRequest().jsonBody(), server.nextRequest().jsonBody())
        }
        withKoogTransport(oneShot = true) { server, factory ->
            client(server, factory).use { client ->
                server.checkPostFailures { streaming ->
                    if (streaming) client.executeStreaming(prompt(), model, emptyList()).toList()
                    else client.execute(prompt(), model, emptyList())
                }
            }
        }
    }

    private fun client(server: MockWebServer, factory: KtorKoogHttpClient.Factory) = GoogleLLMClient(
        apiKey = "mock-api-key",
        settings = GoogleClientSettings(baseUrl = server.url("/gateway/").toString(), fallbackThoughtSignature = fallback),
        httpClientFactory = factory,
    )

    private fun prompt(thinking: GoogleThinkingConfig? = null) = Prompt(
        listOf(Message.User("Look up models", RequestMetaInfo.Empty)),
        id = "gemini-probe",
        params = GoogleParams(maxTokens = 4096, thinkingConfig = thinking),
    )

    private fun checkToolRound(assistant: JsonObject, user: JsonObject, queries: List<String>, signatures: List<String>) {
        val calls = assistant.getValue("parts").jsonArray.map { it.jsonObject }
        val replies = user.getValue("parts").jsonArray.map { it.jsonObject.getValue("functionResponse").jsonObject }
        assertEquals(signatures, calls.map { it.string("thoughtSignature") })
        val functions = calls.map { it.getValue("functionCall").jsonObject }
        assertEquals(queries, functions.map { it.getValue("args").jsonObject.string("query") })
        assertEquals(functions.map { it.string("id") }, replies.map { it.string("id") })
        assertEquals(List(queries.size) { "lookup" }, replies.map { it.string("name") })
        assertTrue(replies.all {
            Json.parseToJsonElement(it.getValue("response").jsonObject.string("result")).jsonObject.string("ok") == "true"
        })
    }

    private fun candidate(parts: String, finishReason: String? = null, tokenUsage: String? = null): String {
        val finish = finishReason?.let { ""","finishReason":"$it"""" }.orEmpty()
        val usage = tokenUsage?.let { ""","usageMetadata":$it""" }.orEmpty()
        return """{"candidates":[{"index":0,"content":{"role":"model","parts":[$parts]}$finish}]$usage}"""
    }

    private fun text(text: String, finishReason: String? = null, tokenUsage: String? = null) =
        candidate("""{"text":"$text"}""", finishReason, tokenUsage)

    private fun call(id: String, signed: Boolean): String {
        val signature = if (signed) ""","thoughtSignature":"opaque-$id"""" else ""
        return """{"functionCall":{"id":"wire-$id","name":"lookup","args":{"query":"$id"}}$signature}"""
    }

    private fun toolStream(vararg ids: String) = sseResponse(
        candidate(ids.mapIndexed { index, id -> call(id, signed = index == 0) }.joinToString(",")),
        """{"candidates":[{"index":0,"finishReason":"STOP"}],"usageMetadata":$usage}""",
    )

    private companion object {
        val model = LLModel(LLMProvider.Google, "gemini-3-pro-preview", listOf(
            LLMCapability.Completion, LLMCapability.Tools, LLMCapability.Thinking,
        ))
        const val fallback = "test-fallback"
        const val usage = """{"promptTokenCount":10,"candidatesTokenCount":4,"thoughtsTokenCount":2,"cachedContentTokenCount":3,"totalTokenCount":16}"""
    }
}
