package io.github.chenlongapps.modelatlas.ai.koog

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.agents.core.tools.ToolParameterDescriptor
import ai.koog.agents.core.tools.ToolParameterType
import ai.koog.http.client.ktor.KtorKoogHttpClient
import ai.koog.prompt.Prompt
import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.RequestMetaInfo
import ai.koog.prompt.streaming.StreamFrame
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
import okhttp3.RequestBody
import okio.BufferedSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue

internal val lookupTools = listOf(ToolDescriptor(
    "lookup", "Find a model",
    requiredParameters = listOf(ToolParameterDescriptor("query", "Model name", ToolParameterType.String)),
))

internal fun Prompt.withToolResults(response: Message.Assistant): Prompt {
    val results = response.parts.filterIsInstance<MessagePart.Tool.Call>().map {
        MessagePart.Tool.Result(it.id, it.tool, """{"ok":true}""")
    }
    return copy(messages = messages + response + Message.User(results, RequestMetaInfo.Empty))
}

internal fun List<StreamFrame>.streamedText(): String =
    filterIsInstance<StreamFrame.TextDelta>().joinToString("") { it.text }

private fun String.sseData() = "data: $this\n\n"

internal fun sseResponse(vararg events: String) = MockResponse.Builder().sseBody(
    events.joinToString("") { it.sseData() }
).build()

private fun MockResponse.Builder.sseBody(body: String): MockResponse.Builder =
    addHeader("Content-Type", "text/event-stream").body(body)

internal fun jsonResponse(body: String) = MockResponse.Builder()
    .addHeader("Content-Type", "application/json").body(body).build()

internal fun MockWebServer.nextRequest(): RecordedRequest =
    requireNotNull(takeRequest(3, TimeUnit.SECONDS))

internal fun RecordedRequest.jsonBody(): JsonObject =
    Json.parseToJsonElement(requireNotNull(body).utf8()).jsonObject

internal fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content

internal suspend fun withKoogTransport(
    oneShot: Boolean = false,
    listener: EventListener = EventListener.NONE,
    block: suspend (MockWebServer, KtorKoogHttpClient.Factory) -> Unit,
) {
    MockWebServer().use { server ->
        server.start()
        HttpClient(OkHttp) {
            followRedirects = false
            engine {
                config {
                    followRedirects(false)
                    followSslRedirects(false)
                    retryOnConnectionFailure(false)
                    eventListener(listener)
                    if (oneShot) {
                        addInterceptor { chain ->
                            val request = chain.request()
                            val original = requireNotNull(request.body)
                            // Apply at the OkHttp boundary, before its HTTP follow-up interceptor.
                            val body = object : RequestBody() {
                                override fun contentType() = original.contentType()
                                override fun contentLength() = original.contentLength()
                                override fun isOneShot() = true
                                override fun writeTo(sink: BufferedSink) = original.writeTo(sink)
                            }
                            chain.proceed(request.newBuilder().method(request.method, body).build())
                        }
                    }
                }
            }
        }.use { http -> block(server, KtorKoogHttpClient.Factory(http)) }
    }
}

internal suspend fun MockWebServer.checkPostFailures(
    request: suspend (streaming: Boolean) -> Unit,
) {
    for (streaming in listOf(false, true)) {
        for (status in listOf(503, 429, 307)) {
            val count = requestCount
            val failureResponse = MockResponse.Builder().code(status)
                .addHeader("Retry-After", "0")
                .addHeader("Location", url("/redirect").toString())
                .build()
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (requestCount == count + 1) failureResponse else MockResponse(code = 400)
            }
            val failure = runCatching { request(streaming) }.exceptionOrNull()
            assertNotNull("HTTP $status must fail (streaming=$streaming)", failure)
            assertEquals("HTTP $status (streaming=$streaming)", count + 1, requestCount)
            assertEquals("POST", nextRequest().method)
        }
    }
}

internal suspend fun checkCancellation(
    newClient: (MockWebServer, KtorKoogHttpClient.Factory) -> LLMClient,
    prompt: Prompt,
    model: LLModel,
    firstEvent: String,
) = coroutineScope {
    for (streaming in listOf(false, true)) {
        for (beforeHeaders in if (streaming) listOf(true, false) else listOf(true)) {
            val cancelled = CompletableDeferred<Unit>()
            val released = CompletableDeferred<Unit>()
            val textReceived = CompletableDeferred<Unit>()
            val finishResponse = CountDownLatch(1)
            val listener = object : EventListener() {
                override fun canceled(call: Call) {
                    cancelled.complete(Unit)
                }

                override fun connectionReleased(call: Call, connection: Connection) {
                    released.complete(Unit)
                }
            }
            withKoogTransport(listener = listener) { server, factory ->
                val first = firstEvent.sseData()
                val response = if (beforeHeaders) {
                    MockResponse.Builder().sseBody(first).headersDelay(10, TimeUnit.SECONDS).build()
                } else {
                    MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
                        .body(object : MockResponseBody {
                            override val contentLength = 2L * first.toByteArray().size

                            override fun writeTo(sink: BufferedSink) {
                                sink.writeUtf8(first).flush()
                                check(finishResponse.await(10, TimeUnit.SECONDS))
                                sink.writeUtf8(first)
                            }
                        }).build()
                }
                server.enqueue(response)

                newClient(server, factory).use { client ->
                    val job = launch {
                        if (streaming) {
                            client.executeStreaming(prompt, model, emptyList()).collect {
                                if (it is StreamFrame.TextDelta) textReceived.complete(Unit)
                            }
                        } else {
                            client.execute(prompt, model, emptyList())
                        }
                    }
                    try {
                        withTimeout(5_000) {
                            withContext(Dispatchers.IO) { server.nextRequest() }
                            if (!beforeHeaders) textReceived.await()
                            job.cancelAndJoin()
                        }
                        val phase = "streaming=$streaming, beforeHeaders=$beforeHeaders"
                        val releasedPromptly = withTimeoutOrNull(1_000) { released.await(); true } ?: false
                        // Ktor 3.3.3 starts the SSE session in the client scope before headers.
                        // Cancelling its collector during that window leaves the HTTP call in flight.
                        val expectTransportCancellation = !streaming || !beforeHeaders
                        assertEquals("OkHttp call cancellation ($phase)", expectTransportCancellation, cancelled.isCompleted)
                        assertEquals("OkHttp connection release ($phase)", expectTransportCancellation, releasedPromptly)
                        assertTrue(job.isCancelled)
                        assertEquals(1, server.requestCount)
                    } finally {
                        finishResponse.countDown()
                        job.cancel()
                    }
                }
            }
        }
    }
}
