package io.github.chenlongapps.modelatlas.ai.koog

import ai.koog.http.client.ktor.KtorKoogHttpClient
import ai.koog.prompt.Prompt
import ai.koog.prompt.executor.clients.openai.OpenAIClientSettings
import ai.koog.prompt.executor.clients.openai.OpenAILLMClient
import ai.koog.prompt.executor.clients.openai.OpenAIResponsesParams
import ai.koog.prompt.executor.clients.openai.base.models.ReasoningEffort
import ai.koog.prompt.executor.clients.openai.models.OpenAIInclude
import ai.koog.prompt.executor.clients.openai.models.ReasoningConfig
import ai.koog.prompt.executor.clients.openai.models.ReasoningSummary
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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KoogOpenAiResponsesCompatibilityTest {
    @Test
    fun streamsTextAndBasicUsageWithOptionalReasoningEffort() = runBlocking {
        withKoogTransport { server, factory ->
            server.enqueue(responseStream(
                textDelta("ans"), textDelta("wer"),
                """{"type":"response.output_text.done","item_id":"msg_probe","output_index":0,"content_index":0,"text":"answer"}""",
                done(0, answer), terminal(output = answer),
            ))
            server.enqueue(jsonResponse(response(output = answer)))
            client(server, factory).use { client ->
                val frames = client.executeStreaming(prompt(ReasoningEffort.HIGH), model, emptyList()).toList()
                assertEquals("answer", frames.streamedText())
                val end = frames.filterIsInstance<StreamFrame.End>().single()
                assertNull(end.finishReason)
                assertEquals(10, end.metaInfo.inputTokensCount)
                assertEquals(6, end.metaInfo.outputTokensCount)
                assertEquals(16, end.metaInfo.totalTokensCount)
                assertNull(end.metaInfo.metadata)
                // 1.4.0 maps the text deltas but does not finalize an output message into a TextComplete.
                assertTrue(frames.toMessageResponse().parts.isEmpty())

                val ordinary = client.execute(prompt(), model, emptyList())
                assertEquals("answer", ordinary.parts.filterIsInstance<MessagePart.Text>().single().text)
                assertEquals(16, ordinary.metaInfo.totalTokensCount)
            }
            val streaming = server.nextRequest()
            assertEquals("POST", streaming.method)
            assertEquals("/gateway/v1/responses", streaming.url.encodedPath)
            assertEquals("Bearer mock-api-key", streaming.headers["Authorization"])
            val body = streaming.jsonBody()
            assertEquals(model.id, body.string("model"))
            assertEquals("false", body.string("store"))
            assertEquals("true", body.string("stream"))
            assertEquals(4096, body.getValue("max_output_tokens").jsonPrimitive.int)
            assertEquals("reasoning.encrypted_content", body.getValue("include").jsonArray.single().jsonPrimitive.content)
            assertEquals("high", body.getValue("reasoning").jsonObject.string("effort"))
            assertFalse(body.containsKey("previous_response_id"))
            val ordinary = server.nextRequest().jsonBody()
            assertFalse(ordinary.containsKey("reasoning"))
            assertFalse(ordinary.containsKey("tools"))
        }
    }

    @Test
    fun returnsTwoToolBatchesAndTheirSignedReasoningInOrder() = runBlocking {
        withKoogTransport { server, factory ->
            server.enqueue(toolStream("a", "b"))
            server.enqueue(toolStream("c"))
            server.enqueue(responseStream(textDelta("answer"), done(0, answer), terminal(output = answer)))
            client(server, factory).use { client ->
                var request = prompt(ReasoningEffort.LOW)
                for (ids in listOf(listOf("a", "b"), listOf("c"))) {
                    val frames = client.executeStreaming(request, model, lookupTools).toList()
                    assertEquals("summary ${ids.first()}", frames.filterIsInstance<StreamFrame.ReasoningDelta>()
                        .joinToString("") { it.summary.orEmpty() })
                    val calls = frames.filterIsInstance<StreamFrame.ToolCallComplete>()
                    assertEquals(ids.map { "call_$it" }, calls.map { it.id })
                    assertEquals(ids, calls.map { it.contentJson.string("query") })
                    // The streamed argument deltas use the output-item ID, while the final result uses call_id.
                    assertEquals(ids.map { "fc_$it" }, frames.filterIsInstance<StreamFrame.ToolCallDelta>()
                        .map { it.id }.distinct())
                    request = request.withToolResults(frames.toMessageResponse())
                }
                val reply = client.executeStreaming(request, model, emptyList()).toList()
                assertEquals("answer", reply.streamedText())
            }

            val tool = server.nextRequest().jsonBody().getValue("tools").jsonArray.single().jsonObject
            assertEquals("function", tool.string("type"))
            assertEquals("lookup", tool.string("name"))
            val second = server.nextRequest().jsonBody()
            val final = server.nextRequest().jsonBody()
            val firstBatch = listOf("rs_a", "call_a", "call_b", "call_a", "call_b")
            checkHistory(second.getValue("input").jsonArray, firstBatch, listOf("a"))
            checkHistory(final.getValue("input").jsonArray, firstBatch + listOf("rs_c", "call_c", "call_c"), listOf("a", "c"))
            assertFalse(final.containsKey("tools"))
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun dropsEncryptedOnlyReasoningFromStreamButKeepsItInOrdinaryResponse() = runBlocking {
        withKoogTransport { server, factory ->
            val item = reasoning("a", visible = false)
            val call = functionCall("a")
            server.enqueue(responseStream(done(0, item), done(1, call), terminal(output = "$item,$call")))
            server.enqueue(jsonResponse(response(output = "$item,$call")))
            server.enqueue(jsonResponse(response(output = answer)))
            client(server, factory).use { client ->
                val prompt = prompt()
                val frames = client.executeStreaming(prompt, model, lookupTools).toList()
                assertTrue(frames.filterIsInstance<StreamFrame.ReasoningComplete>().isEmpty())
                assertEquals("call_a", frames.filterIsInstance<StreamFrame.ToolCallComplete>().single().id)
                val ordinary = client.execute(prompt, model, lookupTools)
                assertEquals("opaque-a", ordinary.parts.filterIsInstance<MessagePart.Reasoning>().single().encrypted)
                client.execute(prompt.withToolResults(ordinary), model, lookupTools)
            }
            server.nextRequest()
            server.nextRequest()
            checkHistory(server.nextRequest().jsonBody().getValue("input").jsonArray,
                listOf("rs_a", "call_a", "call_a"), listOf("a"))
        }
    }

    @Test
    fun reportsFailedIncompleteAndErrorTerminalsAsMissingEnd() = runBlocking {
        withKoogTransport { server, factory ->
            client(server, factory).use { client ->
                for (event in listOf(
                    terminal("failed"),
                    terminal("incomplete"),
                    """{"type":"error","code":"server_error","message":"fixture failure"}""",
                    null,
                )) {
                    val events = listOfNotNull(textDelta("partial"), event)
                    server.enqueue(responseStream(*events.toTypedArray()))
                    val frames = mutableListOf<StreamFrame>()
                    val failure = runCatching {
                        client.executeStreaming(prompt(), model, emptyList()).toList(frames)
                    }.exceptionOrNull()
                    assertTrue(failure is IncompleteStreamException)
                    assertEquals("partial", frames.streamedText())
                    assertTrue(frames.none { it is StreamFrame.End })
                }
            }
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun recollectingCompletedFlowAcceptsTruncatedSecondResponse() = runBlocking {
        withKoogTransport { server, factory ->
            server.enqueue(responseStream(textDelta("first"), terminal()))
            server.enqueue(responseStream(textDelta("partial")))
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
        checkCancellation(::client, prompt(), model, textDelta("partial").withSequence(0))
    }

    @Test
    fun connectionRetryFlagAllows503ReplayButOneShotPreventsFollowUps() = runBlocking {
        withKoogTransport { server, factory ->
            server.enqueue(MockResponse.Builder().code(503).addHeader("Retry-After", "0").build())
            server.enqueue(jsonResponse(response(output = answer)))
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

    private fun client(server: MockWebServer, factory: KtorKoogHttpClient.Factory) = OpenAILLMClient(
        apiKey = "mock-api-key",
        settings = OpenAIClientSettings(baseUrl = server.url("/gateway/v1/").toString(), responsesAPIPath = "responses"),
        httpClientFactory = factory,
    )

    private fun prompt(effort: ReasoningEffort? = null) = Prompt(
        messages = listOf(Message.User("Look up models", RequestMetaInfo.Empty)),
        id = "responses-probe",
        params = OpenAIResponsesParams(
            store = false,
            maxTokens = 4096,
            include = listOf(OpenAIInclude.REASONING_ENCRYPTED_CONTENT),
            reasoning = effort?.let { ReasoningConfig(it, ReasoningSummary.AUTO) },
        ),
    )

    private fun checkHistory(
        input: List<JsonElement>,
        orderedIds: List<String>,
        reasoningIds: List<String>,
    ) {
        val history = input.drop(1).map { it.jsonObject }
        assertEquals(orderedIds, history.map {
            when (it.string("type")) {
                "reasoning" -> it.string("id")
                "function_call" -> {
                    val id = it.string("call_id")
                    assertEquals(id.removePrefix("call_"),
                        Json.parseToJsonElement(it.string("arguments")).jsonObject.string("query"))
                    id
                }
                else -> {
                    assertEquals("function_call_output", it.string("type"))
                    assertEquals("""{"ok":true}""", it.string("output"))
                    it.string("call_id")
                }
            }
        })
        assertEquals(reasoningIds.map { "opaque-$it" },
            history.filter { it.string("type") == "reasoning" }.map { it.string("encrypted_content") })
    }

    private fun toolStream(vararg ids: String): MockResponse {
        val first = ids.first()
        val items = ids.map(::functionCall)
        val reasoning = reasoning(first)
        val events = buildList {
            add("""{"type":"response.reasoning_summary_text.delta","item_id":"rs_$first","output_index":0,"summary_index":0,"delta":"summary $first"}""")
            add(done(0, reasoning))
            ids.forEachIndexed { i, id ->
                add("""{"type":"response.output_item.added","output_index":${i + 1},"item":${functionCall(id, "", "in_progress")}}""")
            }
            // Interleave argument deltas across the parallel calls before either one completes.
            for (delta in listOf("""{\"query\":""", null)) {
                ids.forEachIndexed { i, id ->
                    val fragment = delta ?: """\"$id\"}"""
                    add("""{"type":"response.function_call_arguments.delta","item_id":"fc_$id","output_index":${i + 1},"delta":"$fragment"}""")
                }
            }
            items.forEachIndexed { i, item -> add(done(i + 1, item)) }
            add(terminal(output = (listOf(reasoning) + items).joinToString(",")))
        }
        return responseStream(*events.toTypedArray())
    }

    private fun functionCall(id: String, args: String = """{\"query\":\"$id\"}""", status: String = "completed") =
        """{"type":"function_call","id":"fc_$id","call_id":"call_$id","name":"lookup","arguments":"$args","status":"$status"}"""

    private fun reasoning(id: String, visible: Boolean = true): String {
        val summary = if (visible) """{"type":"summary_text","text":"summary $id"}""" else ""
        return """{"type":"reasoning","id":"rs_$id","summary":[$summary],"encrypted_content":"opaque-$id"}"""
    }

    private fun response(status: String = "completed", output: String = "") =
        """{"id":"resp_probe","created_at":1,"model":"custom-model","status":"$status","output":[$output],"parallel_tool_calls":true,"text":{"format":{"type":"text"}},"usage":$usage}"""

    private fun terminal(status: String = "completed", output: String = "") =
        """{"type":"response.$status","response":${response(status, output)}}"""

    private fun done(index: Int, item: String) =
        """{"type":"response.output_item.done","output_index":$index,"item":$item}"""

    private fun textDelta(text: String) =
        """{"type":"response.output_text.delta","item_id":"msg_probe","output_index":0,"content_index":0,"delta":"$text"}"""

    private fun String.withSequence(index: Int) =
        dropLast(1) + ""","sequence_number":$index}"""

    private fun responseStream(vararg events: String) =
        sseResponse(*events.mapIndexed { index, event -> event.withSequence(index) }.toTypedArray())

    private companion object {
        val model = LLModel(LLMProvider.OpenAI, "custom-model", listOf(
            LLMCapability.Completion, LLMCapability.Tools, LLMCapability.Thinking, LLMCapability.OpenAIEndpoint.Responses,
        ))
        const val answer = """{"type":"message","id":"msg_probe","role":"assistant","status":"completed","content":[{"type":"output_text","text":"answer","annotations":[]}]}"""
        const val usage = """{"input_tokens":10,"input_tokens_details":{"cached_tokens":3},"output_tokens":6,"output_tokens_details":{"reasoning_tokens":2},"total_tokens":16}"""
    }
}
