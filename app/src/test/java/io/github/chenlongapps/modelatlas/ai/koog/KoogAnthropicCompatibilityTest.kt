package io.github.chenlongapps.modelatlas.ai.koog

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.agents.core.tools.ToolParameterDescriptor
import ai.koog.agents.core.tools.ToolParameterType
import ai.koog.http.client.ktor.KtorKoogHttpClient
import ai.koog.prompt.Prompt
import ai.koog.prompt.executor.clients.LLMClientException
import ai.koog.prompt.executor.clients.anthropic.AnthropicClientSettings
import ai.koog.prompt.executor.clients.anthropic.AnthropicLLMClient
import ai.koog.prompt.executor.clients.anthropic.AnthropicParams
import ai.koog.prompt.executor.clients.anthropic.models.AnthropicThinking
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.RequestMetaInfo
import ai.koog.prompt.streaming.StreamFrame
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.TimeUnit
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
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Exercises the published Koog client directly, including the gaps that block runtime integration. */
class KoogAnthropicCompatibilityTest {
    @Test
    fun buildsMessagesRequestAndDecodesTextAndUsage() = runBlocking {
        withClient { server, client ->
            server.enqueue(jsonResponse(textBlock))
            val reply = client.execute(prompt(), model, tools)
            assertEquals("answer", reply.parts.filterIsInstance<MessagePart.Text>().single().text)
            assertEquals("end_turn", reply.finishReason)
            assertEquals(10, reply.metaInfo.inputTokensCount)
            assertEquals(4, reply.metaInfo.outputTokensCount)
            assertEquals(14, reply.metaInfo.totalTokensCount)

            val request = server.nextRequest()
            assertEquals("POST", request.method)
            assertEquals("/gateway/v1/messages", request.url.encodedPath)
            assertEquals("mock-api-key", request.headers["x-api-key"])
            assertEquals("2023-06-01", request.headers["anthropic-version"])
            val body = request.jsonBody()
            assertEquals(model.id, body.string("model"))
            assertEquals(4096, body.getValue("max_tokens").jsonPrimitive.int)
            assertFalse(body.containsKey("thinking"))
            val tool = body.getValue("tools").jsonArray.single().jsonObject
            assertEquals("lookup", tool.string("name"))
            val schema = tool.getValue("input_schema").jsonObject
            assertEquals(listOf("query"), schema.getValue("required").jsonArray.map { it.jsonPrimitive.content })
            val property = schema.getValue("properties").jsonObject.getValue("query").jsonObject
            assertEquals("string", property.string("type"))
        }
    }

    @Test
    fun streamsTextAndUsage() = runBlocking {
        withClient { server, client ->
            server.enqueue(streamResponse(messageStart, *textEvents, messageEnd(), messageStop))
            val frames = client.executeStreaming(prompt(), model, emptyList()).toList()
            assertEquals("answer", frames.filterIsInstance<StreamFrame.TextDelta>().joinToString("") { it.text })
            val end = frames.filterIsInstance<StreamFrame.End>().single()
            assertEquals("end_turn", end.finishReason)
            assertEquals(10, end.metaInfo.inputTokensCount)
            assertEquals(4, end.metaInfo.outputTokensCount)
            assertEquals("true", server.nextRequest().jsonBody().string("stream"))
        }
    }

    @Test
    fun returnsParallelToolResultsInCallOrder() = runBlocking {
        withClient { server, client ->
            server.enqueue(streamResponse(
                messageStart, *toolEvents(0, "call-a", "alpha"), *toolEvents(1, "call-b", "beta"),
                messageEnd("tool_use"), messageStop,
            ))
            server.enqueue(jsonResponse(textBlock))
            val frames = client.executeStreaming(prompt(), model, tools).toList()
            val calls = frames.filterIsInstance<StreamFrame.ToolCallComplete>()
            val ids = listOf("call-a", "call-b")
            assertEquals(ids, calls.map { it.id })
            assertEquals(listOf("alpha", "beta"), calls.map { it.contentJson.string("query") })
            assertEquals("tool_use", frames.filterIsInstance<StreamFrame.End>().single().finishReason)
            val assistant = Message.Assistant(
                calls.map { MessagePart.Tool.Call(it.id, it.name, it.content) },
                frames.filterIsInstance<StreamFrame.End>().single().metaInfo,
            )
            client.execute(withResults(prompt(), assistant), model, tools)
            server.nextRequest()
            val messages = server.nextRequest().jsonBody().getValue("messages").jsonArray
            val sentCalls = messages[1].jsonObject.getValue("content").jsonArray
            val sentResults = messages[2].jsonObject.getValue("content").jsonArray
            assertEquals(ids, sentCalls.map { it.jsonObject.string("id") })
            assertEquals(ids, sentResults.map { it.jsonObject.string("tool_use_id") })
        }
    }

    @Test
    fun roundTripsNonStreamingSignatureAndSendsBudgetOrOff() = runBlocking {
        withClient { server, client ->
            server.enqueue(jsonResponse(
                """{"type":"thinking","thinking":"visible summary","signature":"mock-signature"},
                   {"type":"tool_use","id":"call-a","name":"lookup","input":{"query":"alpha"}}""",
                "tool_use",
            ))
            server.enqueue(jsonResponse(textBlock))
            server.enqueue(jsonResponse(textBlock))
            val request = prompt(AnthropicThinking.Enabled(1024))
            val assistant = client.execute(request, model, tools)
            val thinking = assistant.parts.filterIsInstance<MessagePart.Reasoning>().single()
            assertEquals(listOf("visible summary"), thinking.content)
            assertEquals("mock-signature", thinking.encrypted)
            client.execute(withResults(request, assistant), model, tools)
            client.execute(prompt(AnthropicThinking.Disabled()), model, emptyList())

            val budget = server.nextRequest().jsonBody().getValue("thinking").jsonObject
            assertEquals("enabled", budget.string("type"))
            assertEquals(1024, budget.getValue("budget_tokens").jsonPrimitive.int)
            val messages = server.nextRequest().jsonBody().getValue("messages").jsonArray
            val returned = messages[1].jsonObject.getValue("content").jsonArray.first().jsonObject
            assertEquals("thinking", returned.string("type"))
            assertEquals("visible summary", returned.string("thinking"))
            assertEquals("mock-signature", returned.string("signature"))
            val disabled = server.nextRequest().jsonBody().getValue("thinking").jsonObject
            assertEquals("disabled", disabled.string("type"))
            assertFalse(disabled.containsKey("budget_tokens"))
        }
    }

    @Test
    fun publishedClientDropsStreamingSignatureBeforeToolFollowUp() = runBlocking {
        withClient { server, client ->
            server.enqueue(streamResponse(
                messageStart,
                """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":"","signature":""}}""",
                """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"visible summary"}}""",
                """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"mock-signature"}}""",
                blockStop(0), *toolEvents(1, "call-a", "alpha"), messageEnd("tool_use"), messageStop,
            ))
            val request = prompt(AnthropicThinking.Enabled(1024))
            val frames = client.executeStreaming(request, model, tools).toList()
            assertEquals("visible summary", frames.filterIsInstance<StreamFrame.ReasoningDelta>()
                .joinToString("") { it.text.orEmpty() })
            val reasoning = frames.filterIsInstance<StreamFrame.ReasoningComplete>().single()
            assertNull("Recheck Anthropic admission when Koog preserves the signature", reasoning.encrypted)
            assertEquals("call-a", frames.filterIsInstance<StreamFrame.ToolCallComplete>().single().id)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun publishedClientRejectsRedactedThinking() = runBlocking {
        withClient { server, client ->
            val redacted = """{"type":"redacted_thinking","data":"mock-encrypted-data"}"""
            server.enqueue(jsonResponse("$redacted,$textBlock"))
            server.enqueue(streamResponse(
                messageStart, """{"type":"content_block_start","index":0,"content_block":$redacted}""",
                blockStop(0), messageEnd(), messageStop,
            ))
            val request = prompt(AnthropicThinking.Enabled(1024))
            val ordinary = runCatching { client.execute(request, model, tools) }.exceptionOrNull()
            val streaming = runCatching { client.executeStreaming(request, model, tools).toList() }.exceptionOrNull()
            assertEquals(LLMClientException::class.java, ordinary?.javaClass)
            assertEquals(LLMClientException::class.java, streaming?.javaClass)
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun publishedClientAcceptsStreamWithoutMessageStop() = runBlocking {
        withClient { server, client ->
            server.enqueue(streamResponse(messageStart, *textEvents, messageEnd()))
            val frames = client.executeStreaming(prompt(), model, tools).toList()
            assertEquals("end_turn", frames.filterIsInstance<StreamFrame.End>().single().finishReason)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun retryOnConnectionFailureFalseAloneStillLetsOkHttpReplayPost() = runBlocking {
        withClient { server, client ->
            server.enqueue(MockResponse.Builder().code(503).addHeader("Retry-After", "0").build())
            server.enqueue(jsonResponse(textBlock))
            client.execute(prompt(), model, emptyList())
            assertEquals(2, server.requestCount)
            assertEquals("POST", server.nextRequest().method)
            assertEquals("POST", server.nextRequest().method)
        }
    }

    private fun prompt(thinking: AnthropicThinking? = null) = Prompt(
        listOf(Message.System("Answer briefly", RequestMetaInfo.Empty), Message.User("Look up models", RequestMetaInfo.Empty)),
        id = "mock-prompt",
        params = AnthropicParams(maxTokens = 4096, thinking = thinking),
    )

    private fun withResults(prompt: Prompt, response: Message.Assistant): Prompt {
        val results = response.parts.filterIsInstance<MessagePart.Tool.Call>().map {
            MessagePart.Tool.Result(it.id, it.tool, """{"ok":true}""")
        }
        return prompt.copy(messages = prompt.messages + response + Message.User(results, RequestMetaInfo.Empty))
    }

    private suspend fun withClient(block: suspend (MockWebServer, AnthropicLLMClient) -> Unit) {
        MockWebServer().use { server ->
            server.start()
            HttpClient(OkHttp) {
                followRedirects = false
                engine {
                    config {
                        followRedirects(false)
                        followSslRedirects(false)
                        retryOnConnectionFailure(false)
                    }
                }
            }.use { http ->
                AnthropicLLMClient(
                    apiKey = "mock-api-key",
                    settings = AnthropicClientSettings(
                        baseUrl = server.url("/gateway/v1/").toString(),
                        messagesPath = "messages",
                        modelVersionsMap = mapOf(model to model.id),
                    ),
                    httpClientFactory = KtorKoogHttpClient.Factory(http),
                ).use { client -> block(server, client) }
            }
        }
    }

    private fun MockWebServer.nextRequest(): RecordedRequest =
        requireNotNull(takeRequest(5, TimeUnit.SECONDS))

    private fun RecordedRequest.jsonBody() = Json.parseToJsonElement(requireNotNull(body).utf8()).jsonObject
    private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content

    private fun jsonResponse(content: String, reason: String = "end_turn") = MockResponse.Builder()
        .addHeader("Content-Type", "application/json")
        .body("""{"id":"msg-1","type":"message","role":"assistant","model":"custom-model",
            "content":[$content],"stop_reason":"$reason","usage":{"input_tokens":10,"output_tokens":4}}""")
        .build()

    private fun streamResponse(vararg events: String) = MockResponse.Builder()
        .addHeader("Content-Type", "text/event-stream")
        .body(events.joinToString("") { event ->
            val type = Json.parseToJsonElement(event).jsonObject.string("type")
            "event: $type\ndata: $event\n\n"
        })
        .build()

    private fun blockStop(index: Int) = """{"type":"content_block_stop","index":$index}"""
    private fun messageEnd(reason: String = "end_turn") =
        """{"type":"message_delta","delta":{"stop_reason":"$reason"},"usage":{"output_tokens":4}}"""

    private fun toolEvents(index: Int, id: String, query: String) = arrayOf(
        """{"type":"content_block_start","index":$index,"content_block":{"type":"tool_use","id":"$id","name":"lookup","input":{}}}""",
        """{"type":"content_block_delta","index":$index,"delta":{"type":"input_json_delta","partial_json":"{\"query\":"}}""",
        """{"type":"content_block_delta","index":$index,"delta":{"type":"input_json_delta","partial_json":"\"$query\"}"}}""",
        blockStop(index),
    )

    private companion object {
        val model = LLModel(
            LLMProvider.Anthropic, "custom-model",
            listOf(LLMCapability.Completion, LLMCapability.Tools, LLMCapability.Thinking),
        )
        val tools = listOf(ToolDescriptor(
            "lookup", "Find a model",
            requiredParameters = listOf(ToolParameterDescriptor("query", "Model name", ToolParameterType.String)),
        ))
        const val textBlock = """{"type":"text","text":"answer"}"""
        const val messageStart = """{"type":"message_start","message":{"id":"msg-1","role":"assistant","type":"message","model":"custom-model","content":[],"usage":{"input_tokens":10,"output_tokens":0}}}"""
        const val messageStop = """{"type":"message_stop"}"""
        val textEvents = arrayOf(
            """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"answer"}}""",
            """{"type":"content_block_stop","index":0}""",
        )
    }
}
