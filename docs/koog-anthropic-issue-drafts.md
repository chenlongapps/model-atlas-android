# Koog Anthropic Issue 草稿

以下两份英文草稿可独立提交，分别覆盖尚未找到对应修复的行为。可运行夹具使用占位签名和密文，只访问本机 MockWebServer。签名丢失已有独立跟踪。 [本地复现用例](../app/src/test/java/io/github/chenlongapps/modelatlas/ai/koog/KoogAnthropicCompatibilityTest.kt) · [上游 #1959](https://github.com/JetBrains/koog/issues/1959)

## Draft 1 · Anthropic Messages cannot decode or round-trip redacted thinking blocks

**Environment**

`ai.koog:prompt-executor-anthropic-client:1.4.0`, `http-client-ktor:1.4.0`, Ktor OkHttp engine 3.3.3, JVM test.

**Minimal reproduction**

Use `AnthropicLLMClient` against a local server. Set `AnthropicParams(maxTokens = 4096, thinking = AnthropicThinking.Enabled(1024))`. For `execute`, have the server return:

```json
{"id":"msg_1","type":"message","role":"assistant","model":"mock","content":[{"type":"redacted_thinking","data":"opaque-fixture"},{"type":"text","text":"answer"}],"stop_reason":"end_turn","usage":{"input_tokens":10,"output_tokens":4}}
```

For `executeStreaming(...).toList()`, serve the same block as SSE `data` at `content_block_start`, with the standard surrounding events:

```text
message_start
content_block_start {"index":0,"content_block":{"type":"redacted_thinking","data":"opaque-fixture"}}
content_block_stop {"index":0}
message_delta {"delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":4}}
message_stop
```

Runnable fixture in Model Atlas:

```sh
./gradlew :app:testDebugUnitTest --tests '*KoogAnthropicCompatibilityTest.publishedClientRejectsRedactedThinking'
```

**Actual**

Both paths throw `LLMClientException` during decoding. The sealed `AnthropicContent` model has a `thinking` variant and lacks a `redacted_thinking` variant.

**Expected**

Decode the block as opaque data and keep its type and position in the assistant turn. When the turn includes a tool call and the caller sends its result, the next request should reproduce the original block with its `data` unchanged. The same applies to a mixture of signed thinking and redacted thinking. [Anthropic extended thinking](https://platform.claude.com/docs/en/build-with-claude/thinking)

## Draft 2 · Anthropic streaming accepts EOF after message_delta without message_stop

**Environment**

`ai.koog:prompt-executor-anthropic-client:1.4.0`, `http-client-ktor:1.4.0`, Ktor OkHttp engine 3.3.3, JVM test.

**Minimal reproduction**

Point `AnthropicLLMClient` at a local endpoint. Return HTTP 200 with `Content-Type: text/event-stream` and these events, then close the response body:

```text
data: {"type":"message_start","message":{"id":"msg_1","role":"assistant","type":"message","model":"mock","content":[],"usage":{"input_tokens":10,"output_tokens":0}}}

data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}

data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"partial"}}

data: {"type":"content_block_stop","index":0}

data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":4}}

```

Collect `executeStreaming(prompt, model, emptyList()).toList()`. The Model Atlas fixture reproduces this behavior with the published client:

```sh
./gradlew :app:testDebugUnitTest --tests '*KoogAnthropicCompatibilityTest.publishedClientAcceptsStreamWithoutMessageStop'
```

**Actual**

The flow completes normally and yields `StreamFrame.End` with `finishReason == "end_turn"`. The client emits that frame when it receives `message_delta`. Its `message_stop` branch only logs the event, so `requireEndFrame()` accepts this EOF.

**Expected**

A flow that ends before `message_stop` should fail as incomplete. A complete stream should retain the usage and stop reason from `message_delta` and emit its terminal frame after `message_stop`. A valid-looking tool call in an incomplete reply should never lead to tool execution. [Anthropic streaming](https://platform.claude.com/docs/en/build-with-claude/streaming)
