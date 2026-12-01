package io.github.chenlongapps.modelatlas.ai.openai

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmReasoningEffort
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmTimeouts
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.LlmUsage
import io.github.chenlongapps.modelatlas.ai.LlmToolDefinition
import io.github.chenlongapps.modelatlas.ai.transport.LlmTransport
import io.github.chenlongapps.modelatlas.di.DataModule
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.*
import org.junit.Test

class OpenAiCompatibleClientTest {
    private val request = LlmRequest(listOf(
        LlmMessage(LlmRole.SYSTEM, "简洁回答"),
        LlmMessage(LlmRole.USER, "你好\n\"世界\""),
        LlmMessage(LlmRole.ASSISTANT, "你好"),
        LlmMessage(LlmRole.USER, "继续"),
    ))

    @Test fun serializesOrderedContextAndDecodesNormalResponse() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(jsonResponse(SUCCESS))
            server.start()
            val client = client()
            val result = client.complete(config(server), request.copy(temperature = 0.3, maxOutputTokens = 50))
            assertEquals("你好 🌍", result.content)
            assertEquals("stop", result.finishReason)
            assertEquals("response-id", result.id)
            assertEquals("actual-model", result.modelId)
            assertEquals(10L, result.usage?.inputTokens)
            assertEquals(2L, result.usage?.outputTokens)
            assertEquals(12L, result.usage?.totalTokens)
            val sent = server.takeRequest()
            assertEquals("POST", sent.method)
            assertEquals("/gateway/v1/chat/completions", sent.url.encodedPath)
            assertEquals("Bearer test-secret", sent.headers["Authorization"])
            assertEquals("application/json", sent.headers["Accept"])
            val json = Json.parseToJsonElement(requireNotNull(sent.body).utf8()).jsonObject
            assertEquals("configured-model", json.getValue("model").jsonPrimitive.content)
            assertEquals("false", json.getValue("stream").jsonPrimitive.content)
            assertEquals("0.3", json.getValue("temperature").jsonPrimitive.content)
            assertEquals("50", json.getValue("max_tokens").jsonPrimitive.content)
            val messages = json.getValue("messages").jsonArray.map { it.jsonObject }
            assertEquals(listOf("system", "user", "assistant", "user"), messages.map { it.getValue("role").jsonPrimitive.content })
            assertEquals(request.messages.map { it.content }, messages.map { it.getValue("content").jsonPrimitive.content })
        }
    }

    @Test fun supportsDifferentEndpointsKeysModelsAndOmitsUnsetOptions() = runBlocking {
        MockWebServer().use { first ->
            MockWebServer().use { second ->
                first.enqueue(jsonResponse(SUCCESS))
                second.enqueue(jsonResponse(SUCCESS))
                first.start()
                second.start()
                val client = client()
                client.complete(config(first, "/v1"), request)
                client.complete(LlmConfig(second.url("/custom/").toString(), "other-key", "other-model"), request)
                assertEquals("/v1/chat/completions", first.takeRequest().url.encodedPath)
                val sent = second.takeRequest()
                assertEquals("/custom/chat/completions", sent.url.encodedPath)
                assertEquals("Bearer other-key", sent.headers["Authorization"])
                val json = Json.parseToJsonElement(requireNotNull(sent.body).utf8()).jsonObject
                assertEquals("other-model", json.getValue("model").jsonPrimitive.content)
                assertFalse(json.containsKey("reasoning_effort"))
                assertFalse(json.containsKey("temperature"))
                assertFalse(json.containsKey("max_tokens"))
            }
        }
    }

    @Test fun explicitlySendsEffortForNamespacedAliasAndReportsRejectionsWithoutReplay() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            val model = "provider/next-alias"
            val config = LlmConfig(server.url("/v1").toString(), "test-secret", model, reasoningEffort = LlmReasoningEffort.HIGH)
            val failure = """{"error":{"param":"reasoning_effort","code":"unsupported_value","message":"secret diagnostic"}}"""
            server.enqueue(jsonResponse(SUCCESS))
            server.enqueue(MockResponse.Builder().code(400).body(failure).build())
            server.enqueue(sseResponse("event: error\ndata: $failure\n\n"))
            client.complete(config, request)
            val http = runCatching { client.complete(config, request) }.exceptionOrNull()
            val stream = runCatching {
                client.stream(config, request.copy(tools = listOf(searchTool))).toList()
            }.exceptionOrNull()
            for (error in listOf(http, stream)) {
                assertTrue(error is LlmException.ThinkingRejected)
                assertFalse(error.toString().contains("secret diagnostic"))
            }
            assertEquals(3, server.requestCount)
            repeat(3) {
                val sent = requireNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                val body = Json.parseToJsonElement(requireNotNull(sent.body).utf8()).jsonObject
                assertEquals(JsonPrimitive(model), body["model"])
                assertEquals(JsonPrimitive("high"), body["reasoning_effort"])
            }
        }
    }

    @Test fun sendsOffAndMaximumEffortsVerbatim() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = client()
            for ((effort, wireValue) in listOf(LlmReasoningEffort.NONE to "none", LlmReasoningEffort.MAX to "max")) {
                server.enqueue(jsonResponse(SUCCESS))
                val config = LlmConfig(server.url("/custom/v1").toString(), "test-secret", "unknown-model", reasoningEffort = effort)
                client.complete(config, request)
                val sent = requireNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                val body = Json.parseToJsonElement(requireNotNull(sent.body).utf8()).jsonObject
                assertEquals(JsonPrimitive(wireValue), body["reasoning_effort"])
            }
        }
    }

    @Test fun serializesToolsAndDecodesNonStreamingCalls() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(jsonResponse("""{"choices":[{"index":0,"message":{"role":"assistant","content":null,"tool_calls":[
                {"id":"one","type":"function","function":{"name":"search_models","arguments":"{}"}},
                {"id":"two","type":"function","function":{"name":"search_models","arguments":"{\"limit\":1}"}}
                ]},"finish_reason":"tool_calls"}]}"""))
            server.enqueue(jsonResponse(SUCCESS))
            val client = client()
            val offered = request.copy(tools = listOf(searchTool))
            val response = client.complete(config(server), offered)
            assertEquals("", response.content)
            assertEquals("tool_calls", response.finishReason)
            assertEquals(listOf(LlmToolCall("one", "search_models", "{}"), LlmToolCall("two", "search_models", """{"limit":1}""")), response.toolCalls)

            val body = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            val tool = body.getValue("tools").jsonArray.single().jsonObject
            assertEquals("function", tool.getValue("type").jsonPrimitive.content)
            val function = tool.getValue("function").jsonObject
            assertEquals(searchTool.name, function.getValue("name").jsonPrimitive.content)
            assertEquals(searchTool.description, function.getValue("description").jsonPrimitive.content)
            assertEquals(searchTool.parameters, function.getValue("parameters"))

            client.complete(config(server), offered.copy(messages = offered.messages +
                LlmMessage(LlmRole.ASSISTANT, null, toolCalls = response.toolCalls) +
                response.toolCalls.map { LlmMessage(LlmRole.TOOL, "{}", toolCallId = it.id) }))
            val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
                .getValue("messages").jsonArray.takeLast(3).map { it.jsonObject }
            assertEquals(listOf("assistant", "tool", "tool"), sent.map { it.getValue("role").jsonPrimitive.content })
            assertEquals(listOf("one", "two"), sent.drop(1).map { it.getValue("tool_call_id").jsonPrimitive.content })
            assertTrue(sent.first().getValue("tool_calls").jsonArray.none { "index" in it.jsonObject })
        }
    }

    @Test fun streamAssemblesInterleavedToolFieldsByIndexOnlyAfterDone() = runBlocking {
        val fragments = listOf(
            """{"choices":[{"index":0,"delta":{"tool_calls":[
                {"index":1,"id":"ca","type":"function","function":{"name":"get_","arguments":"{\"id\":\""}},
                {"index":0,"id":"ca","type":"function","function":{"name":"search_","arguments":"{\"query\":\""}}
            ]}}]}""",
            """{"choices":[{"index":0,"delta":{"tool_calls":[
                {"index":0,"id":"ll_a","function":{"name":"models","arguments":"DeepSeek\"}"}},
                {"index":1,"id":"ll_b","function":{"name":"model_detail","arguments":"lab/id\"}"}}
            ]}}]}""",
            """{"choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}]}""",
            """{"choices":[],"usage":{"total_tokens":15}}""",
        ).joinToString("") { "data: ${it.replace("\n", "")}\n\n" }
        MockWebServer().use { server ->
            server.start()
            val offered = request.copy(tools = listOf(searchTool))
            server.enqueue(sseResponse(fragments + "data: [DONE]\n\n"))
            server.enqueue(sseResponse(fragments))
            val client = client()
            val chunks = client.stream(config(server), offered).toList()
            assertEquals("tool_calls", chunks.first().finishReason)
            assertEquals(15L, chunks[1].usage?.totalTokens)
            assertEquals(listOf(
                LlmToolCall("call_a", "search_models", """{"query":"DeepSeek"}"""),
                LlmToolCall("call_b", "get_model_detail", """{"id":"lab/id"}"""),
            ), chunks.last().toolCalls)
            val seen = mutableListOf<LlmToolCall>()
            val failure = runCatching { client.stream(config(server), offered).collect { seen += it.toolCalls } }.exceptionOrNull()
            assertTrue(failure is LlmException.Protocol)
            assertTrue(seen.isEmpty())
        }
    }

    @Test fun reportsToolRejectionWithoutReturningRemoteDetailsOrResending() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(400)
                .body("""{"error":{"code":"unsupported_parameter","param":"tools","message":"test-secret"}}""").build())
            val offered = request.copy(tools = listOf(searchTool))
            val error = runCatching { client().stream(config(server), offered).toList() }.exceptionOrNull()!!
            assertTrue(error is LlmException.ToolsUnsupported)
            assertRedacted(error)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun streamsFragmentedUtf8CommentsMultilineDataAndTrailingUsage() = runBlocking {
        MockWebServer().use { server ->
            val sse = "\uFEFF: heartbeat\r\n\r\n" +
                "event: message\r\nid: 1\r\ndata: {\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":null}}]}\r\n\r\n" +
                "data: {\"choices\":[{\"index\":0,\n" +
                "data: \"delta\":{\"content\":\"你好 🌍\"}}],\"unknown\":true}\n\n" +
                event("", "stop") +
                "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":2,\"total_tokens\":5}}\n\n" +
                "data: [DONE]\n\n"
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/event-stream; charset=utf-8")
                .chunkedBody(sse, 1).build())
            server.start()
            val chunks = client().stream(config(server), request).toList()
            assertEquals(3, chunks.size)
            assertEquals("你好 🌍", chunks[0].content)
            assertEquals("stop", chunks[1].finishReason)
            assertEquals(5L, chunks[2].usage?.totalTokens)
            val sent = server.takeRequest()
            assertEquals("text/event-stream", sent.headers["Accept"])
            assertEquals("true", Json.parseToJsonElement(requireNotNull(sent.body).utf8()).jsonObject.getValue("stream").jsonPrimitive.content)
        }
    }

    @Test fun streamsVisibleReasoningSeparatelyFromAnswerText() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(sseResponse(
                """data: {"choices":[{"index":0,"delta":{"reasoning_content":"先比较"}}]}""" + "\n\n" +
                    """data: {"choices":[{"index":0,"delta":{"reasoning_content":{"other":true},"reasoning":"再核对","content":"结果"}}]}""" +
                    "\n\n" + event("", "stop") + "data: [DONE]\n\n",
            ))
            server.start()
            val chunks = client().stream(config(server), request).toList()
            assertEquals(listOf("先比较", "再核对", ""), chunks.filter { it.responseContext == null }.map { it.reasoning })
            assertEquals(listOf("", "结果", ""), chunks.filter { it.responseContext == null }.map { it.content })
        }
    }

    @Test fun streamsProviderReasoningSummaryAndIgnoresEncryptedOrDuplicateDetails() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(sseResponse(
                """
                data: {"choices":[{"index":0,"delta":{"reasoning_details":[{"type":"reasoning.summary","summary":"Summary"}]}}]}

                data: {"choices":[{"index":0,"delta":{"reasoning_details":[{"type":"reasoning.encrypted","data":"hidden"}]}}]}

                data: {"choices":[{"index":0,"delta":{"reasoning":" continues","reasoning_details":[{"type":"reasoning.text","text":" continues"}]}}]}

                data: {"choices":[{"index":0,"delta":{"content":"Answer"},"finish_reason":"stop"}]}

                data: [DONE]

                """.trimIndent() + "\n",
            ))
            server.start()
            val chunks = client().stream(config(server), request).toList()
            assertEquals(listOf("Summary", " continues", ""), chunks.filter { it.responseContext == null }.map { it.reasoning })
            assertEquals("Answer", chunks.single { it.content.isNotEmpty() }.content)
        }
    }

    @Test fun streamIsColdAndEachCollectionIsAnIndependentRequest() = runBlocking {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(sseResponse(event("hello") + "data: [DONE]\n\n")) }
            server.start()
            val stream = client().stream(config(server), request)
            assertEquals(0, server.requestCount)
            repeat(2) { assertEquals("hello", stream.toList().single { it.content.isNotEmpty() }.content) }
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun preservesProviderSpecificReasoningOnlyAtTheOriginalChatEndpoint() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url("/v1/chat/completions")).build())
            }.build()
            val client = client(http)
            val deepSeek = LlmConfig("https://api.deepseek.com/v1", "fixture-key", "deepseek-flash")
            server.enqueue(sseResponse(
                """data: {"choices":[null,{"index":0,"delta":{"reasoning_content":"先","reasoning":"display"}}]}""" + "\n\n" +
                    """data: {"choices":[{"index":0,"delta":{"reasoning_content":"核对","content":"答"},"finish_reason":"stop"}]}""" +
                    "\n\ndata: [DONE]\n\n",
            ))
            val chunks = client.stream(deepSeek, request).toList()
            assertEquals("先核对", chunks.joinToString("") { it.reasoning })
            val native = requireNotNull(chunks.last().responseContext)
            val followUp = request.copy(messages = request.messages + listOf(
                LlmMessage(LlmRole.ASSISTANT, "答", responseContext = native), LlmMessage(LlmRole.USER, "Follow up"),
            ))
            for (config in listOf(deepSeek, LlmConfig("https://api.deepseek.com/other/v1", "fixture-key", "deepseek-flash"))) {
                server.enqueue(jsonResponse(SUCCESS))
                client.complete(config, followUp)
            }
            server.takeRequest()
            val same = requireNotNull(server.takeRequest().body).utf8()
            val foreign = requireNotNull(server.takeRequest().body).utf8()
            assertTrue(same.contains(""""reasoning_content":"先核对""""))
            assertFalse(foreign.contains("reasoning_content"))
            assertFalse(same.contains(""""reasoning":"""))
        }
    }

    @Test fun openRouterPreservesIndexedDetailsAndExplicitCacheCounts() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url("/api/v1/chat/completions")).build())
            }.build()
            val client = client(http)
            val config = LlmConfig("https://openrouter.ai/api/v1", "fixture-key", "routed-model")
            val frames = listOf(
                """null""",
                """{"choices":[{"index":0,"delta":{"reasoning_details":[{"index":1,"type":"reasoning.encrypted","data":"op"},null]}}]}""",
                """{"choices":[{"index":0,"delta":{"reasoning_details":[{"index":0,"type":"reasoning.text","text":"summary","signature":null},{"index":1,"type":"reasoning.encrypted","data":"aque"}]}}]}""",
                """{"choices":[{"index":0,"delta":{"reasoning_details":[{"index":0,"type":"reasoning.text","signature":"signed"}],"content":"answer"},"finish_reason":"stop"}]}""",
                """{"choices":[],"usage":{"cached_tokens":15,"prompt_tokens_details":{"cached_tokens":0,"cache_write_tokens":3}}}""",
                "[DONE]",
            ).joinToString("") { "data: $it\n\n" }
            server.enqueue(sseResponse(frames))
            val chunks = client.stream(config, request).toList()
            assertEquals("summary", chunks.joinToString("") { it.reasoning })
            assertEquals(LlmUsage(null, null, null, 0, cacheCreationInputTokens = 3), chunks.last().usage)
            val context = requireNotNull(chunks.last().responseContext)
            val next = request.copy(messages = request.messages + listOf(
                LlmMessage(LlmRole.ASSISTANT, "answer", responseContext = context),
                LlmMessage(LlmRole.USER, "continue"),
            ))
            server.enqueue(jsonResponse(SUCCESS))
            client.complete(config, next)
            server.takeRequest()
            val sent = Json.parseToJsonElement(requireNotNull(server.takeRequest().body).utf8()).jsonObject
            val assistant = sent.getValue("messages").jsonArray[sent.getValue("messages").jsonArray.lastIndex - 1].jsonObject
            assertEquals(Json.parseToJsonElement("""[
                {"index":0,"type":"reasoning.text","text":"summary","signature":"signed"},
                {"index":1,"type":"reasoning.encrypted","data":"opaque"}
            ]"""), assistant["reasoning_details"])
        }
    }

    @Test fun mistralKeepsThinkingAndAnswerPartsFromTheSameFrame() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url("/v1/chat/completions")).build())
            }.build()
            val client = client(http)
            val config = LlmConfig("https://api.mistral.ai/v1", "fixture-key", "magistral-small")
            val parts = """[{"type":"thinking","thinking":[{"type":"text","text":"check"}]},{"type":"text","text":"answer"}]"""
            server.enqueue(sseResponse(
                """data: {"choices":[{"index":0,"delta":{"content":$parts},"finish_reason":"stop"}]}""" + "\n\ndata: [DONE]\n\n",
            ))
            val chunks = client.stream(config, request).toList()
            assertEquals("check", chunks.joinToString("") { it.reasoning })
            assertEquals("answer", chunks.joinToString("") { it.content })
            val next = request.copy(messages = request.messages + listOf(
                LlmMessage(LlmRole.ASSISTANT, "answer", responseContext = requireNotNull(chunks.last().responseContext)),
                LlmMessage(LlmRole.USER, "continue"),
            ))
            server.enqueue(jsonResponse(SUCCESS))
            client.complete(config, next)
            server.takeRequest()
            val sent = Json.parseToJsonElement(requireNotNull(server.takeRequest().body).utf8()).jsonObject.getValue("messages").jsonArray
            assertEquals(Json.parseToJsonElement(parts), sent[sent.lastIndex - 1].jsonObject["content"])
        }
    }

    @Test fun officialRequestAsksForTailUsageAndUsesTheCurrentOutputLimit() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url("/v1/chat/completions")).build())
            }.build()
            val config = LlmConfig("https://api.openai.com/v1", "fixture-key", "o3")
            server.enqueue(sseResponse(event("answer", "stop") + "data: [DONE]\n\n"))
            client(http).stream(config, request.copy(maxOutputTokens = 128)).toList()
            val request = Json.parseToJsonElement(requireNotNull(server.takeRequest().body).utf8()).jsonObject
            assertEquals(JsonPrimitive(128), request["max_completion_tokens"])
            assertEquals(JsonPrimitive("developer"), request.getValue("messages").jsonArray.first().jsonObject["role"])
            assertEquals(JsonPrimitive(true), request["stream_options"]?.jsonObject?.get("include_usage"))
            assertFalse("max_tokens" in request)
        }
    }

    @Test fun partialAndFilteredRepliesCannotCompleteAndPostFinishContentIsRejected() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val cases = listOf(
                event("partial", "length") to LlmException.Incomplete::class.java,
                event("", "content_filter") to LlmException.Terminated::class.java,
                event("answer", "stop") + event("unexpected") to LlmException.Protocol::class.java,
                "" to LlmException.Protocol::class.java,
            )
            for ((frames, type) in cases) {
                server.enqueue(sseResponse(frames + "data: [DONE]\n\n"))
                val seen = mutableListOf<LlmChunk>()
                val result = runCatching { client().stream(config(server), request).toList(seen) }
                assertTrue(type.isInstance(result.exceptionOrNull()))
                assertTrue(seen.none { it.responseContext != null || it.toolCalls.isNotEmpty() })
            }
        }
    }

    @Test fun httpErrorsAreTypedRedactedAndNotRetried() = runBlocking {
        for (status in listOf(302, 401, 403, 404, 429, 500, 503)) {
            MockWebServer().use { server ->
                server.enqueue(MockResponse.Builder().code(status).addHeader("Retry-After", "120")
                    .addHeader("Location", "/forwarded").body("test-secret private conversation").build())
                server.start()
                for (streaming in listOf(false, true)) {
                    if (streaming) server.enqueue(MockResponse.Builder().code(status).addHeader("Retry-After", "120").build())
                    val error = assertThrows(LlmException.Http::class.java) {
                        runBlocking {
                            if (streaming) client().stream(config(server), request).toList()
                            else client().complete(config(server), request)
                        }
                    }
                    assertEquals(status, error.statusCode)
                    assertEquals(120L, error.retryAfterSeconds)
                    assertNull(error.cause)
                    assertFalse(error.toString().contains("test-secret"))
                    assertEquals(if (streaming) 2 else 1, server.requestCount)
                }
            }
        }
    }

    @Test fun malformedNormalResponsesFailWithoutRawPayloads() = runBlocking {
        for (body in listOf("not-json test-secret", "{}", "{\"choices\":[]}",
            "{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":null}}]}")) {
            MockWebServer().use { server ->
                server.enqueue(jsonResponse(body))
                server.start()
                val error = assertThrows(LlmException.Protocol::class.java) {
                    runBlocking { client().complete(config(server), request) }
                }
                assertRedacted(error)
            }
        }
    }

    @Test fun serverRetryAfterZeroCannotReplayPaidPost() = runBlocking {
        for (status in listOf(408, 503)) {
            MockWebServer().use { server ->
                server.enqueue(MockResponse.Builder().code(status).addHeader("Retry-After", "0").build())
                server.enqueue(jsonResponse(SUCCESS))
                server.start()
                val error = assertThrows(LlmException.Http::class.java) {
                    runBlocking { client().complete(config(server), request) }
                }
                assertEquals(status, error.statusCode)
                assertEquals(0L, error.retryAfterSeconds)
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test fun rejectsMalformedOrTruncatedStreamsAndWrongContentType(): Unit = runBlocking {
        for (body in listOf("data: invalid test-secret\n\n", event("partial"),
            "data: [DONE]", "data: {}\n\n", "", event("", "stop"))) {
            MockWebServer().use { server ->
                server.enqueue(sseResponse(body))
                server.start()
                assertThrows(LlmException.Protocol::class.java) {
                    runBlocking { client().stream(config(server), request).toList() }
                }
            }
        }
        MockWebServer().use { server ->
            server.enqueue(jsonResponse(SUCCESS))
            server.start()
            assertThrows(LlmException.Protocol::class.java) {
                runBlocking { client().stream(config(server), request).toList() }
            }
        }
    }

    @Test fun handlesInBandServiceErrorsWithoutExposingMessages() = runBlocking {
        MockWebServer().use { server ->
            val errorBody = "{\"error\":{\"message\":\"test-secret private conversation\",\"code\":\"failure\"}}"
            server.enqueue(jsonResponse(errorBody))
            server.enqueue(sseResponse(event("partial") + "data: $errorBody\n\n"))
            server.start()
            for (streaming in listOf(false, true)) {
                val error = assertThrows(LlmException.Remote::class.java) {
                    runBlocking {
                        if (streaming) client().stream(config(server), request).toList()
                        else client().complete(config(server), request)
                    }
                }
                assertRedacted(error)
            }
        }
    }

    @Test fun mapsOfflineFailureWithoutRetainingSensitiveCause() {
        val http = OkHttpClient.Builder().addInterceptor { throw IOException("test-secret at https://private.test") }.build()
        val error = assertThrows(LlmException.Network::class.java) {
            runBlocking { client(http).complete(LlmConfig("https://example.test/v1/", "test-secret", "model"), request) }
        }
        assertRedacted(error)
    }

    @Test fun readAndOverallTimeoutsCoverHeadersAndStreamBody() = runBlocking {
        for (streaming in listOf(false, true)) {
            for (overall in listOf(false, true)) {
                MockWebServer().use { server ->
                    val response = if (streaming) MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
                        .body(event("late") + "data: [DONE]\n\n").bodyDelay(1, TimeUnit.SECONDS).build()
                    else MockResponse.Builder().body(SUCCESS).headersDelay(1, TimeUnit.SECONDS).build()
                    server.enqueue(response)
                    server.start()
                    val timeout = LlmTimeouts(readMillis = if (overall) 5_000 else 100, callMillis = if (overall) 100 else 5_000)
                    val config = LlmConfig(server.url("/v1/").toString(), "test-secret", "model", timeout)
                    assertThrows(LlmException.Timeout::class.java) {
                        runBlocking {
                            if (streaming) client().stream(config, request).toList()
                            else client().complete(config, request)
                        }
                    }
                    assertEquals(1, server.requestCount)
                }
            }
        }
    }

    @Test fun cancellationBeforeHeadersCancelsCallPromptly() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val call = AtomicReference<Call>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            call.set(chain.call())
            started.complete(Unit)
            check(release.await(5, TimeUnit.SECONDS))
            throw IOException("cancelled")
        }.build()
        try {
            val job = async { client(http).complete(LlmConfig("https://example.test/v1/", "test-secret", "model"), request) }
            withTimeout(2_000) { started.await() }
            withTimeout(2_000) { job.cancelAndJoin() }
            assertTrue(call.get().isCanceled())
            assertTrue(job.isCancelled)
        } finally { release.countDown() }
    }

    @Test fun cancellationDuringBlockedBodyReadClosesConnectionForBothModes() = runBlocking {
        for (streaming in listOf(false, true)) {
            MockWebServer().use { server ->
                val reading = CompletableDeferred<Unit>()
                val cancelled = CompletableDeferred<Unit>()
                val http = DataModule.httpClient().newBuilder().eventListener(object : EventListener() {
                    override fun canceled(call: Call) { cancelled.complete(Unit) }
                }).addInterceptor { chain ->
                    val response = chain.proceed(chain.request())
                    val body = response.body
                    val source = object : ForwardingSource(body.source()) {
                        override fun read(sink: Buffer, byteCount: Long): Long {
                            reading.complete(Unit)
                            return super.read(sink, byteCount)
                        }
                    }.buffer()
                    response.newBuilder().body(object : ResponseBody() {
                        override fun contentType() = body.contentType()
                        override fun contentLength() = body.contentLength()
                        override fun source() = source
                    }).build()
                }.build()
                server.enqueue(MockResponse.Builder().addHeader("Content-Type", if (streaming) "text/event-stream" else "application/json")
                    .body(if (streaming) event("late") else SUCCESS).bodyDelay(3, TimeUnit.SECONDS).build())
                server.start()
                val job = async {
                    if (streaming) client(http).stream(config(server), request).toList()
                    else client(http).complete(config(server), request)
                }
                withTimeout(2_000) { reading.await() }
                withTimeout(2_000) { job.cancelAndJoin(); cancelled.await() }
                assertTrue(job.isCancelled)
            }
        }
    }

    @Test fun earlyCollectorExitAndConsumerErrorsReleaseResponseWithoutWrapping() = runBlocking {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(sseResponse(event("hello") + event("world") + "data: [DONE]\n\n")) }
            server.start()
            val cancelled = mutableListOf<Call>()
            val http = DataModule.httpClient().newBuilder().eventListener(object : EventListener() {
                override fun canceled(call: Call) { synchronized(cancelled) { cancelled += call } }
            }).build()
            assertEquals("hello", client(http).stream(config(server), request).first().content)
            val expected = IllegalStateException("consumer failure")
            val actual = assertThrows(IllegalStateException::class.java) {
                runBlocking { client(http).stream(config(server), request).collect { throw expected } }
            }
            // 协程 debug stack recovery 可能复制异常，但不能将其包装成 LlmException。
            assertEquals(expected.message, actual.message)
            assertSame(expected, generateSequence<Throwable>(actual) { it.cause }.last())
            assertEquals(2, synchronized(cancelled) { cancelled.size })
        }
    }

    @Test fun successfulAndFailedParsingCloseResponseBodies() = runBlocking {
        for (streaming in listOf(false, true)) {
            for (valid in listOf(false, true)) {
                var closed = false
                val buffer = Buffer().writeUtf8(if (!valid) "invalid" else if (streaming) event("hello") + "data: [DONE]\n\n" else SUCCESS)
                val source = object : ForwardingSource(buffer) {
                    override fun close() { closed = true; super.close() }
                }.buffer()
                val stableBody = object : ResponseBody() {
                    override fun contentType() = (if (streaming) "text/event-stream" else "application/json").toMediaType()
                    override fun contentLength() = -1L
                    override fun source() = source
                }
                val http = OkHttpClient.Builder().addInterceptor { chain ->
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(stableBody).build()
                }.build()
                try {
                    if (streaming) client(http).stream(LlmConfig("https://example.test/v1/", "test-secret", "model"), request).toList()
                    else client(http).complete(LlmConfig("https://example.test/v1/", "test-secret", "model"), request)
                    assertTrue(valid)
                } catch (_: LlmException.Protocol) { assertFalse(valid) }
                assertTrue(closed)
            }
        }
    }

    @Test fun rejectsOversizedResponsesAndEvents() = runBlocking {
        for (streaming in listOf(false, true)) {
            val payload = "x".repeat(if (streaming) 1024 * 1024 + 1 else 8 * 1024 * 1024 + 1)
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body((if (streaming) "data: $payload\n\n" else payload).toResponseBody(
                        (if (streaming) "text/event-stream" else "application/json").toMediaType(),
                    )).build()
            }.build()
            assertThrows(LlmException.Protocol::class.java) {
                runBlocking {
                    if (streaming) client(http).stream(LlmConfig("https://example.test/v1/", "test-secret", "model"), request).toList()
                    else client(http).complete(LlmConfig("https://example.test/v1/", "test-secret", "model"), request)
                }
            }
        }
    }

    @Test fun unsafeConfigurationFailsBeforeNetworkAndConfigToStringIsRedacted(): Unit = runBlocking {
        var requests = 0
        val http = OkHttpClient.Builder().addInterceptor { requests++; throw IOException("unexpected") }.build()
        for (url in listOf("invalid", "http://example.com/v1/", "https://user:password@example.com/", "https://example.com/?key=secret", "https://example.com/#fragment")) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { client(http).complete(LlmConfig(url, "test-secret", "model"), request) }
            }
        }
        assertEquals(0, requests)
        assertFalse(LlmConfig("https://example.test/v1/", "test-secret", "model").toString().contains("test-secret"))
        for (key in listOf("", " ", "key\nheader")) {
            assertThrows(IllegalArgumentException::class.java) { LlmConfig("https://example.test/", key, "model") }
        }
        assertThrows(IllegalArgumentException::class.java) { LlmRequest(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { request.copy(temperature = Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { request.copy(maxOutputTokens = 0) }
        assertThrows(IllegalArgumentException::class.java) { LlmTimeouts(callMillis = 0) }
    }

    private val searchTool = LlmToolDefinition("search_models", "Search models", buildJsonObject {
        put("type", "object")
        put("additionalProperties", false)
    })

    private fun client(http: OkHttpClient = DataModule.httpClient()) = OpenAiCompatibleClient(LlmTransport(http, Dispatchers.IO))
    private fun assertRedacted(error: Throwable) {
        generateSequence(error) { it.cause }.forEach {
            assertTrue(it is LlmException)
            assertFalse(it.toString().contains("test-secret"))
            assertFalse(it.toString().contains("private conversation"))
            assertFalse(it.toString().contains("https://private.test"))
        }
    }
    private fun config(server: MockWebServer, path: String = "/gateway/v1/") =
        LlmConfig(server.url(path).toString(), "test-secret", "configured-model")
    private fun jsonResponse(body: String) = MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()
    private fun sseResponse(body: String) = MockResponse.Builder().addHeader("Content-Type", "text/event-stream").body(body).build()
    private fun event(text: String, reason: String? = null): String =
        "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"$text\"},\"finish_reason\":${reason?.let { "\"$it\"" } ?: "null"}}]}\n\n"

    private companion object {
        const val SUCCESS = """{"id":"response-id","model":"actual-model","choices":[{"index":0,"message":{"role":"assistant","content":"你好 🌍"},"finish_reason":"stop"}],"usage":{"prompt_tokens":10,"completion_tokens":2,"total_tokens":12},"future_field":true}"""
    }
}
