package io.github.chenlongapps.modelatlas.ai.transport

import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.apiBaseUrl
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink

/** 共享连接池、取消和响应边界。协议客户端负责编解码与业务终止条件。 */
@Singleton
internal class LlmTransport @Inject constructor(
    private val client: OkHttpClient,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
) {
    suspend fun <T> complete(
        config: LlmConfig,
        endpoint: LlmConfig.() -> HttpUrl,
        offersTools: Boolean,
        encode: () -> String,
        decode: (String) -> T,
    ): T = withContext(dispatcher) {
        withResponse(config, config.endpoint(), encode(), offersTools, streaming = false) { response ->
            val body = network {
                val source = response.body.source()
                if (source.request(MAX_RESPONSE_BYTES + 1)) throw LlmException.Protocol()
                Charsets.UTF_8.newDecoder().decodeLlmUtf8(source.readByteArray())
            }
            decode(body)
        }
    }

    fun <T> stream(
        config: LlmConfig,
        endpoint: LlmConfig.() -> HttpUrl,
        offersTools: Boolean,
        encode: () -> String,
        consume: suspend FlowCollector<T>.(ServerSentEvents) -> Unit,
    ): Flow<T> = flow {
        withResponse(config, config.endpoint(), encode(), offersTools, streaming = true) { response ->
            if (response.body.contentType()?.let { it.type == "text" && it.subtype == "event-stream" } != true) {
                throw LlmException.Protocol()
            }
            consume(ServerSentEvents(response.body.source()))
        }
    }.flowOn(dispatcher)

    suspend fun nextEvent(events: ServerSentEvents): ServerSentEvent? {
        coroutineContext.ensureActive()
        return network { events.nextEvent() }
    }

    fun throwRemoteError(error: JsonElement?, config: LlmConfig, offersTools: Boolean): Nothing {
        checkRemoteError(error, config, offersTools)
        throw LlmException.Remote()
    }

    private fun checkRemoteError(
        error: JsonElement?,
        config: LlmConfig,
        offersTools: Boolean,
        checkParameters: Boolean = true,
    ) {
        if (error.isContextRejection()) throw LlmException.ContextExceeded()
        if (!checkParameters) return
        if (config.reasoningEffort != null && error.isThinkingRejection()) throw LlmException.ThinkingRejected()
        if (offersTools && error.isToolRejection()) throw LlmException.ToolsUnsupported()
    }

    private suspend fun <T> withResponse(
        config: LlmConfig,
        url: HttpUrl,
        body: String,
        offersTools: Boolean,
        streaming: Boolean,
        consume: suspend (Response) -> T,
    ): T = coroutineScope {
        val http = client.newBuilder()
            .connectTimeout(config.timeouts.connectMillis, TimeUnit.MILLISECONDS)
            .readTimeout(config.timeouts.readMillis, TimeUnit.MILLISECONDS)
            .writeTimeout(config.timeouts.writeMillis, TimeUnit.MILLISECONDS)
            .callTimeout(config.timeouts.callMillis, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        val jsonBody = body.toRequestBody("application/json; charset=utf-8".toMediaType())
        // retryOnConnectionFailure(false) 不阻止 503 + Retry-After: 0 等 HTTP follow-up。
        // 标记不可重放，确保一次调用最多发送一次付费 POST。
        val oneShotBody = object : RequestBody() {
            override fun contentType() = jsonBody.contentType()
            override fun contentLength() = jsonBody.contentLength()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) = jsonBody.writeTo(sink)
        }
        val call = http.newCall(Request.Builder().url(url)
            .apply {
                when (config.protocol) {
                    LlmProtocol.ANTHROPIC_MESSAGES -> {
                        header("x-api-key", config.apiKey)
                        header("anthropic-version", "2023-06-01")
                    }
                    LlmProtocol.GEMINI_GENERATE_CONTENT -> header("x-goog-api-key", config.apiKey)
                    LlmProtocol.CHAT_COMPLETIONS, LlmProtocol.OPENAI_RESPONSES ->
                        header("Authorization", "Bearer ${config.apiKey}")
                }
            }
            .header("Accept", if (streaming) "text/event-stream" else "application/json")
            .post(oneShotBody).build())
        // 持续覆盖响应头之后的阻塞 body/SSE 读取，不仅在等待 enqueue 回调时支持取消。
        val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            network { awaitResponse(call) }.use { response ->
                if (!response.isSuccessful) {
                    val checkParameters = (offersTools || config.reasoningEffort != null) &&
                        response.code in PARAMETER_REJECTION_STATUSES
                    if (checkParameters || response.code in CONTEXT_REJECTION_STATUSES) {
                        val error = readError(response)
                        coroutineContext.ensureActive()
                        checkRemoteError(error, config, offersTools, checkParameters)
                    }
                    throw LlmException.Http(
                        statusCode = response.code,
                        retryAfterSeconds = response.header("Retry-After")?.toLongOrNull()?.takeIf { it >= 0 },
                    )
                }
                consume(response)
            }
        } finally {
            cancellation.cancel()
            call.cancel()
        }
    }

    private suspend fun awaitResponse(call: Call): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { continuation.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response, onCancellation = { _, value, _ -> value.close() })
            }
        })
    }

    private fun readError(response: Response): JsonElement? = try {
        val json = LlmJson.parseToJsonElement(response.peekBody(8_192).string()) as? JsonObject
        json?.get("error") ?: json
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun JsonElement?.isContextRejection(): Boolean {
        val error = this as? JsonObject ?: return false
        return error["code"].stringValue()?.lowercase() in CONTEXT_REJECTION_CODES ||
            error["type"].stringValue()?.lowercase() in CONTEXT_REJECTION_CODES ||
            CONTEXT_REJECTION_MESSAGE.containsMatchIn(error["message"].stringValue().orEmpty())
    }

    private fun JsonElement?.isThinkingRejection(): Boolean {
        val error = this as? JsonObject ?: return false
        val parameter = error["param"].stringValue().orEmpty()
        if (parameter.isNotEmpty()) {
            return parameter.equals("reasoning", ignoreCase = true) || parameter.equals("thinking", ignoreCase = true) ||
                THINKING_PARAMETER.containsMatchIn(parameter)
        }
        val message = error["message"].stringValue().orEmpty()
        return THINKING_PARAMETER.containsMatchIn(message) || THINKING_REJECTION.containsMatchIn(message)
    }

    private fun JsonElement?.isToolRejection(): Boolean {
        val error = this as? JsonObject ?: return false
        val code = (error["code"] as? JsonPrimitive)?.contentOrNull?.lowercase()
        if (code in TOOL_REJECTION_CODES) return true
        val parameter = (error["param"] as? JsonPrimitive)?.contentOrNull?.lowercase()
        val message = (error["message"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
        val mentionsTools = parameter in setOf("tools", "tool_choice", "tool_calls") ||
            listOf(
                "tools", "tool calling", "tool use", "tool calls", "tool_calls", "function calling",
                "function_declarations", "functiondeclarations",
            ).any { it in message }
        val unsupported = code in setOf("unsupported_parameter", "unsupported_value", "not_supported") ||
            listOf(
                "does not support", "do not support", "not supported", "unsupported", "not implemented",
                "unrecognized request argument", "unknown parameter", "unexpected keyword argument",
            ).any { it in message }
        return mentionsTools && unsupported
    }

    private suspend fun <T> network(block: suspend () -> T): T = try { block() }
    catch (_: InterruptedIOException) {
        coroutineContext.ensureActive()
        throw LlmException.Timeout()
    } catch (_: IOException) {
        coroutineContext.ensureActive()
        throw LlmException.Network()
    }

    private companion object {
        val PARAMETER_REJECTION_STATUSES = setOf(400, 422, 501)
        val CONTEXT_REJECTION_STATUSES = setOf(400, 413, 422)
        val CONTEXT_REJECTION_CODES = setOf(
            "context_length_exceeded", "context_window_exceeded", "model_context_window_exceeded",
            "input_token_limit_exceeded", "prompt_too_long",
        )
        val CONTEXT_REJECTION_MESSAGE = Regex(
            """\b(?:prompt (?:is )?too long|context (?:length|window) (?:was |is )?exceeded|""" +
                """exceed(?:s|ed)? [^.\n]{0,60}(?:context (?:length|window|limit)|input token limit)|""" +
                """maximum context length is [^.\n]{0,60}(?:requested|resulted)|""" +
                """input token count(?: \([^)]{1,20}\))? (?:exceeds the maximum number of tokens|is \d+ but [^.\n]{0,60} only supports up to))\b""",
            RegexOption.IGNORE_CASE,
        )
        val THINKING_PARAMETER = Regex(
            """\b(?:reasoning[._](?:effort|summary)|output_config|thinking(?:_?config|_?level|\.type|\.display)|include_?thoughts)\b""",
            RegexOption.IGNORE_CASE,
        )
        val THINKING_REJECTION = Regex(
            """["'`](?:thinking|reasoning)["'`]|\bthinking (?:is )?(?:not supported|unsupported)\b|\bdoes not support thinking\b""",
            RegexOption.IGNORE_CASE,
        )
        val TOOL_REJECTION_CODES = setOf("tool_calling_not_supported", "tools_not_supported", "unsupported_tools")
        const val MAX_RESPONSE_BYTES = 8L * 1024 * 1024
    }
}

internal fun LlmConfig.apiEndpoint(path: String): HttpUrl {
    val base = apiBaseUrl()
    return base.newBuilder().apply {
        if (!base.encodedPath.endsWith('/')) addPathSegment("")
    }.addPathSegments(path).build()
}
