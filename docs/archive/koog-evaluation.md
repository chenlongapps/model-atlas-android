# Koog 可行性验证

本页记录评估时的行为和上游修复进度。现行实现见[请求协议](../llm-api.md)。

截至 2026-12-01，验证使用已发布的 [Koog 1.4.0](https://github.com/JetBrains/koog/releases/tag/1.4.0) 客户端及 Ktor 3.3.3 的 OkHttp 引擎。原生 Gemini 客户端发布为 [`1.4.0-beta`](https://central.sonatype.com/artifact/ai.koog/prompt-executor-google-client/1.4.0-beta)。三种客户端均独立验收。以下运行结果来自 JVM MockWebServer 和请求体检查，线上模型、网关及设备端行为待验证。

| 协议 | 当时的验证状态 | 验收条件 |
| --- | --- | --- |
| OpenAI Chat Completions | 生产使用现有 `OpenAiCompatibleClient` | 新协议走独立入口，现有 URL、Bearer 认证、请求和历史继续按[请求契约](../llm-api.md)处理。 |
| Anthropic Messages | Koog 1.4.0 未通过 | 原样回传有签名和隐藏的推理块，校验 `message_stop`，并通过下述传输门槛。 |
| OpenAI Responses | Koog 1.4.0 普通响应和部分流式路径可用，未通过 | 在 `store=false` 时完整回传加密推理和工具上下文，验证已完成状态，能区分失败、不完整与服务端终止，并通过传输门槛。 |
| Gemini GenerateContent | Koog 1.4.0-beta 普通响应和部分流式路径可用，未通过 | 原样回传实际签名及所在 part，正确关联工具 ID、终止原因和尾部用量，验证认证传递，并通过传输门槛。 |

## Anthropic Messages

- 已验证自定义根路径及模型 ID、认证头、普通和流式正文、用量、并行工具回执及普通响应的签名回传。Koog 类型可表达省略思考参数、显式预算和关闭，自适应方式与思考档位需按目标模型确认。
- `content_block_start` 没有传递 `thinking.signature`，`signature_delta` 未建模，流组装产生的 `ReasoningComplete.encrypted` 为空。工具回执构建需要签名。该问题已有 Issue，两个 PR 提供签名修复，另一个 PR 补了连续推理块边界及仅带签名的块。三个 PR 均未合并。 [#1959](https://github.com/JetBrains/koog/issues/1959) · [#2010](https://github.com/JetBrains/koog/pull/2010) · [#2241](https://github.com/JetBrains/koog/pull/2241) · [#2262](https://github.com/JetBrains/koog/pull/2262)
- 普通响应和 SSE 的 `redacted_thinking` 共用缺少该变体的 `AnthropicContent`，解码即失败。`message_delta` 提前发出 `End`，`message_stop` 仅记录日志，因而收到用量后立即 EOF 也会被接受。已核对最新发布版、默认分支及相关 PR 差异，未找到覆盖这两项的修复。 [Koog 1.4.0 Messages 源码](https://github.com/JetBrains/koog/tree/1.4.0/prompt/prompt-executor/prompt-executor-clients/prompt-executor-anthropic-client) · [Koog 默认分支快照](https://github.com/JetBrains/koog/tree/b1fb988fa8fed99556b056fa818e834b51bc19ff/prompt/prompt-executor/prompt-executor-clients/prompt-executor-anthropic-client) · [最小复现与 Issue 草稿](../koog-anthropic-issue-drafts.md)

## OpenAI Responses

- 普通和流式正文、流式推理摘要、输入／输出／总 Token 数已验证。发送 `store=false` 和 `include=["reasoning.encrypted_content"]`，支持省略 `reasoning` 或显式选择 `reasoning.effort`。两批工具调用覆盖首批并行、参数分片交错、按 `call_id` 回执和原顺序回传带摘要的加密推理项。 [OpenAI 推理指南](https://developers.openai.com/api/docs/guides/reasoning) · [Responses 流事件](https://developers.openai.com/api/reference/resources/responses/streaming-events)
- 普通响应保留仅包含 `encrypted_content` 的推理项，流式路径在摘要和正文都为空时丢弃该项。工具参数增量标识是 `item_id`，完成帧用 `call_id`。普通 SSE 文本能增量显示，`toMessageResponse()` 缺少最终文本项，后续历史需要验证正文完整性。输入／输出明细中的缓存及推理 Token 未映射。 [#2287](https://github.com/JetBrains/koog/issues/2287) · [#2291](https://github.com/JetBrains/koog/pull/2291) · [#2271](https://github.com/JetBrains/koog/issues/2271) · [#2272](https://github.com/JetBrains/koog/pull/2272) · [#2335](https://github.com/JetBrains/koog/pull/2335)
- `response.completed` 生成 `End`，其 `finishReason` 为空。`response.failed`、`response.incomplete`、内联 `error` 和首次收集中的 EOF 都以缺少 `End` 失败。相关 PR 仍开放，合入后须确认失败帧能阻止后续工具请求。 [#2314](https://github.com/JetBrains/koog/pull/2314) · [#2317](https://github.com/JetBrains/koog/pull/2317)

## Gemini GenerateContent

- 原生 `generateContent` 与 `streamGenerateContent?alt=sse` 已验证。默认构造把 API Key 加进 `key` 查询参数，应用接入前需验证 `x-goog-api-key` 请求头与无凭据日志。已验证省略思考配置、显式 `thinkingLevel` 和预算零的编码。同帧用量保留输入、输出、总数、缓存和思考 Token。真实模型支持的档位及关闭方式另验。 [GenerateContent 参考](https://ai.google.dev/api/generate-content) · [Gemini 思考签名规则](https://docs.cloud.google.com/gemini-enterprise-agent-platform/models/thinking/thought-signatures)
- 两批工具可以组装匹配的回执，但 SSE 路径丢弃 `functionCall` 上的 `thoughtSignature`，请求构造随即用 fallback 替代。普通路径保留附在工具调用上的签名，却会重建服务端提供的调用 ID，并给原本无签名的并行调用补 fallback。生产验收要求签名、part 位置及调用关联都符合服务端契约。 [Koog Google 客户端源码](https://github.com/JetBrains/koog/tree/1.4.0/prompt/prompt-executor/prompt-executor-clients/prompt-executor-google-client) · [已合入的 #1601](https://github.com/JetBrains/koog/pull/1601) · [已合入的 #2303](https://github.com/JetBrains/koog/pull/2303)
- 首次收集遇 EOF、错误对象或损坏 JSON 会失败，`SAFETY` 等终止原因作为 `End` 交付。若用量晚于 `finishReason`，带空 `candidates` 的用量帧被忽略，省略 `candidates` 的用量帧会解码失败。

## 传输与接入

- Responses 和 Gemini 共用的 `requireEndFrame()` 在 Flow 外保存结束状态。同一 Flow 首次成功、再次收集时若收到截断响应，会正常返回而缺少 `End`。接入时每次请求须独立校验终止，流完整成功后才执行整批工具。 [Koog 终止校验源码](https://github.com/JetBrains/koog/blob/1.4.0/prompt/prompt-model/src/commonMain/kotlin/ai/koog/prompt/streaming/StreamFrameFlowExt.kt)
- Responses 与 Gemini 的普通请求在等待响应头时可取消底层连接。SSE 收到首帧后取消也会释放连接。等待 SSE 响应头时，取消只结束收集协程，测试在 1 秒内未观察到 OkHttp 取消或连接释放。Ktor 3.3.3 在客户端作用域启动 SSE 会话，收集方取消等待时尚未拿到可关闭的会话。生产适配须覆盖这段取消窗口。 [Ktor SSE 会话源码](https://github.com/ktorio/ktor/blob/3.3.3/ktor-client/ktor-client-core/common/src/io/ktor/client/plugins/sse/builders.kt#L1170-L1202)
- 关闭连接失败重试仍允许 OkHttp 在 HTTP 503 + `Retry-After: 0` 时重放 POST。Responses 与 Gemini 的测试传输将请求体标记为 `isOneShot()`，验证普通和流式的 503、429、307 均只发一次，重定向保持关闭。生产适配须覆盖完整调用超时、响应大小限制和错误脱敏。Koog 会格式化 Prompt，并可能读取 HTTP 错误体，应用运行时不得启用可输出这些内容的日志后端。
- 生产集成按协议各自通过后推进。确认目标模型、工具回传、思考参数与终止行为，复用现有的无重放和响应大小限制，验证 Android 打包及设备发请求。已有验证中 Koog 原生 OkHttp 模块为 JVM 构件，在本项目选中 Koog Android 变体时出现 `NoClassDefFoundError: ai/koog/utils/io/Coroutines_jvmKt`。本次 Koog 依赖使用 `testImplementation`。 [选测命令](../testing.md#ai)

Koog 可行性阶段的 JVM 定向验证共 51 项通过、0 失败、0 跳过。Anthropic 8 项、Responses 7 项、Gemini 8 项，现有 Chat Completions 和冒烟配置 28 项。`releaseRuntimeClasspath` 无 Koog 构件。
