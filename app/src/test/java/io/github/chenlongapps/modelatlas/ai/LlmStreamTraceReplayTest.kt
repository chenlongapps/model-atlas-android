package io.github.chenlongapps.modelatlas.ai

import io.github.chenlongapps.modelatlas.ai.anthropic.AnthropicMessagesClient
import io.github.chenlongapps.modelatlas.ai.gemini.GeminiGenerateContentClient
import io.github.chenlongapps.modelatlas.ai.openai.OpenAiCompatibleClient
import io.github.chenlongapps.modelatlas.ai.responses.OpenAiResponsesClient
import io.github.chenlongapps.modelatlas.ai.transport.LlmTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmStreamTraceReplayTest {
    private val transport = LlmTransport(OkHttpClient(), Dispatchers.IO)
    private val client = ProtocolLlmClient(
        OpenAiCompatibleClient(transport), OpenAiResponsesClient(transport),
        AnthropicMessagesClient(transport), GeminiGenerateContentClient(transport),
    )
    private val request = LlmRequest(
        listOf(LlmMessage(LlmRole.USER, "Look up a and b")),
        tools = listOf(LlmToolDefinition("lookup", "Look up an ID", JsonObject(mapOf("type" to JsonPrimitive("object"))))),
    )

    @Test fun chatReplaysParallelCallsAndTrailingUsageUnderConcurrentCollection() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            repeat(2) { server.enqueue(trace("chat-completions", lineEnding = "\r")) }
            val flow = client.stream(config(server, LlmProtocol.CHAT_COMPLETIONS), request)
            val first = async { flow.toList() }
            val second = async { flow.toList() }
            for (chunks in listOf(first.await(), second.await())) {
                assertEquals("先检查", chunks.joinToString("") { it.reasoning })
                val calls = chunks.single { it.toolCalls.isNotEmpty() }.toolCalls
                assertEquals(listOf("c1", "c2"), calls.map { it.id })
                assertEquals(listOf("""{"id":"a"}""", """{"id":"b"}"""), calls.map { it.arguments })
                assertEquals(LlmUsage(18, 6, 24, 0, 3), chunks.single { it.usage != null }.usage)
            }
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun responsesReconcilesInterleavedPartsAndKeepsSummaryAndCiphertext() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(trace("responses"))
            val chunks = client.stream(config(server, LlmProtocol.OPENAI_RESPONSES), request).toList()
            assertEquals("Answer!", chunks.joinToString("") { it.content })
            assertEquals("AlphaBeta", chunks.joinToString("") { it.reasoning })
            val reasoning = requireNotNull(chunks.last().responseContext).items.first().jsonObject
            assertEquals(JsonPrimitive("opaque"), reasoning["encrypted_content"])
            assertEquals(JsonPrimitive("Alpha"), reasoning.getValue("summary").jsonArray.single().jsonObject["text"])
        }
    }

    @Test fun anthropicReplaysEmptySignedAndRedactedBlocksWithCumulativeUsage() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(trace("anthropic"))
            val chunks = client.stream(config(server, LlmProtocol.ANTHROPIC_MESSAGES), request).toList()
            assertEquals("答案", chunks.joinToString("") { it.content })
            assertEquals("核对", chunks.joinToString("") { it.reasoning })
            val terminal = chunks.last()
            val parts = requireNotNull(terminal.responseContext).items.map { it.jsonObject }
            assertEquals(JsonPrimitive(""), parts[0]["thinking"])
            assertEquals(JsonPrimitive("first"), parts[0]["signature"])
            assertEquals(JsonPrimitive("opaque"), parts[1]["data"])
            assertEquals(JsonPrimitive("second"), parts[2]["signature"])
            assertEquals(LlmUsage(12, 4, null, 9, cacheCreationInputTokens = 0), terminal.usage)
        }
    }

    @Test fun geminiKeepsSignatureOnlyTailAndRejectsAbruptEofBeforeUsage() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(trace("gemini"))
            server.enqueue(trace("gemini", transform = { it.dropLast(1) }))
            val config = config(server, LlmProtocol.GEMINI_GENERATE_CONTENT, "gemini-3-flash-preview")
            val chunks = client.stream(config, request).toList()
            val terminal = chunks.last()
            assertEquals(listOf("first", "second"), terminal.toolCalls.map { it.id })
            assertEquals(LlmUsage(10, 4, 17, 0, 3), terminal.usage)
            assertEquals(JsonPrimitive("tail-only"), terminal.responseContext?.items?.last()?.jsonObject?.get("thoughtSignature"))
            val truncated = mutableListOf<LlmChunk>()
            assertTrue(runCatching { client.stream(config, request).toList(truncated) }.exceptionOrNull() is LlmException.Protocol)
            assertTrue(truncated.none { it.toolCalls.isNotEmpty() || it.responseContext != null })
        }
    }

    private fun config(server: MockWebServer, protocol: LlmProtocol, model: String = "fixture-model") =
        LlmConfig(server.url("/gateway/v1/").toString(), "fixture-key", model, protocol = protocol)

    private fun trace(name: String, lineEnding: String = "\n", transform: (String) -> String = { it }): MockResponse {
        val body = requireNotNull(javaClass.getResourceAsStream("/llm-traces/$name.sse"))
            .bufferedReader().use { it.readText() }
        return MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
            .chunkedBody(transform(body).replace("\n", lineEnding), 7).build()
    }
}
