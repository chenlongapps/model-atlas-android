package io.github.chenlongapps.modelatlas.ai

/** 不保留远端 body/message、请求或底层异常 cause，避免错误上报泄露密钥及对话内容。 */
sealed class LlmException(message: String) : Exception(message) {
    class Http(val statusCode: Int, val retryAfterSeconds: Long?) : LlmException("LLM HTTP error ($statusCode)")
    class ContextExceeded : LlmException("LLM context window exceeded")
    class ThinkingRejected : LlmException("LLM service rejected thinking settings")
    class ToolsUnsupported : LlmException("LLM service rejected tool calling")
    class Network : LlmException("LLM network request failed")
    class Timeout : LlmException("LLM request timed out")
    class Protocol : LlmException("Invalid or incomplete LLM response")
    class Remote : LlmException("LLM service reported an error")
    class Incomplete : LlmException("LLM service returned an incomplete response")
    class UnsupportedContinuation : LlmException("LLM service requires an unsupported continuation or output mode")
    class Terminated : LlmException("LLM service terminated the response")
}
