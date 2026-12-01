# LLM 请求协议

`LlmClient` 提供 `suspend complete()` 和冷 `Flow stream()`。应用按 `LlmConfig.protocol` 分发至 Chat Completions、OpenAI Responses、Anthropic Messages 或 Gemini GenerateContent，共用无日志的 OkHttp、SSE 读取器、取消和错误处理。协议数据由客户端转换为统一响应，原生回传内容随请求上下文传递。客户端不访问[配置存储](chat.md#配置存储)。

## 配置与调用

| 项目 | 约定 |
| --- | --- |
| `LlmConfig` | 每次显式传入 API 根路径、API Key、服务实际 Model ID；默认使用 Chat Completions，会话配置可切换协议 |
| API 根路径 | 例如 `https://gateway.example.com/openai/v1/`；按协议追加 `chat/completions`、`responses`、`messages` 或 Gemini 的 `models/{model}:generateContent`／`streamGenerateContent`；填写含所需版本前缀的根路径 |
| URL 安全 | `LlmConfig.validate()` 不联网；仅 HTTPS，拒绝 userinfo、query、fragment。仅本机开发／MockWebServer 允许 `localhost`、`127.0.0.1`、`[::1]` 的 HTTP，不放宽 Android 明文策略 |
| `LlmRequest` | 有序的 system／user／assistant／tool 消息，可选函数工具定义、`temperature` 和 `maxOutputTokens` |
| 默认超时 | 连接 15 秒、空闲读取 60 秒、写入 30 秒、完整调用 300 秒；可覆盖为正值 |

### 思考控制

四个协议共用 `LlmConfig.reasoningEffort`，统一档位为默认（`null`）、关闭（`none`）、低（`low`）、中（`medium`）、高（`high`）、极高（`xhigh`）、最大（`max`）。默认省略所有可选思考控制字段。可用档位仅由 API 协议决定，自定义 API 地址、未知模型和服务商别名均可手动选择。实际模型支持情况由服务端校验。识别出思考参数被拒绝时，聊天显示脱敏提示，保留所选档位，不降级或自动重发。

| 协议 | 显式参数 |
| --- | --- |
| OpenAI Chat Completions | 六个显式档位原样写入顶层 `reasoning_effort`。 [Chat Completions API](https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create) |
| OpenAI Responses | 六个显式档位原样写入 `reasoning.effort`。低至最大同时请求 `summary="auto"`。原生加密上下文的 `include` 独立于思考配置。 [Responses API](https://developers.openai.com/api/reference/resources/responses/methods/create) |
| Anthropic Messages | 关闭发送 `thinking.type="disabled"`，省略 `output_config`。低至最大发送 `thinking.type="adaptive"`、`thinking.display="summarized"` 和对应的 `output_config.effort`，省略自定义采样温度。 [隐式与显式思考](https://platform.claude.com/docs/en/build-with-claude/thinking) · [Effort](https://platform.claude.com/docs/en/build-with-claude/effort) |
| Gemini GenerateContent | `generationConfig.thinkingConfig.thinkingLevel` 支持 `LOW`、`MEDIUM`、`HIGH`、`XHIGH`，并请求 `includeThoughts=true`。关闭和最大在菜单中禁用。 [GenerateContent API](https://ai.google.dev/api/generate-content) |

## OpenAI Chat Completions

- OpenAI 官方主机 `api.openai.com` 使用 `max_completion_tokens`，并在 SSE 请求中启用 `stream_options.include_usage`。已知 OpenAI 官方推理模型使用 `developer` 指令角色。其他主机保留 `max_tokens` 和 `system`，读取其已返回的用量。普通和 SSE 响应只取 index 0，支持正文、拒绝文本和 Mistral 结构化文本块。 [Chat Completions API](https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create)
- 可见推理优先读取字符串 `reasoning_content`、`reasoning`，再读取 `reasoning_details` 摘要／文本和结构化思考块。密文不显示。原生回传按同协议、端点和模型匹配，DeepSeek 回传 `reasoning_content`，OpenRouter 回传有序 `reasoning_details`，Mistral 回传结构化 `content`。有显式索引的流式详情按索引组装，缺少索引的块保持各自的边界。自定义网关按标准字段发送。 [DeepSeek 思考模式](https://api-docs.deepseek.com/guides/thinking_mode/) · [OpenRouter 推理 Token](https://openrouter.ai/docs/guides/best-practices/reasoning-tokens) · [Mistral 思考模式](https://docs.mistral.ai/inference/conversations/reasoning)
- 用量按累计快照逐字段更新，零按报告值保留。读取输入、输出、总数及推理数，缓存读取兼容 `prompt_tokens_details.cached_tokens`、`prompt_cache_hit_tokens` 和 `cached_tokens`，缓存写入读取 `prompt_tokens_details.cache_write_tokens`。收到 `[DONE]` 后一次交付用量。 [OpenRouter 缓存用量](https://openrouter.ai/blog/tutorials/prompt-caching-sticky-routing/)
- 工具定义使用 `tools[].type="function"` 和 `function.{name,description,parameters}`，参数需要 JSON Schema 对象。空工具表省略 `tools`。
- Assistant 的 `tool_calls` 保留调用 ID、函数名和参数 JSON 字符串。每个结果用 `role="tool"`、对应的 `tool_call_id` 和结构化 JSON 文本发送。同一批的调用消息位于所有结果之前；并行查询以原调用顺序回传，与完成顺序无关。[检测到工具循环](chat.md#本地目录工具)后的总结请求省略 `tools`，保留此前完整的调用和结果配对。
- 普通响应直接读取完整的调用数组。SSE 按 `delta.tool_calls[].index` 拼接 ID、名称和参数片段，按索引顺序交付。非空调用数组要求 `finish_reason="tool_calls"`，并校验调用 ID 在当前批中唯一。收到 `[DONE]` 才发出调用和原生上下文，编排等待流正常结束。带正文的兼容响应可省略 `finish_reason`。空流、结束后新增内容、截断、过滤及遗留 `function_call` 分别按对应失败处理。

## OpenAI Responses

- 发送 `POST responses`、`store=false` 和 `include=["reasoning.encrypted_content"]`。按消息顺序构造 `input`，以 `max_output_tokens` 和 `temperature` 传递已设置的请求参数。[Responses 请求参考](https://developers.openai.com/api/reference/resources/responses/methods/create)
- `output_text` 和拒绝信息作为正文，`reasoning_summary_text` 作为可见思考摘要。流以 `response.completed` 且 `status="completed"` 的输出快照确认成功。正文、拒绝和摘要按输出项与 part 索引分别校验，首个 part 可即时显示，其余在完成时按输出顺序补齐，再交付工具和用量。普通响应同样验证 `status`。输入、输出、总 Token 数及缓存输入、推理 Token 数分别读取，缺失保留为空。 [Responses 流事件](https://developers.openai.com/api/reference/resources/responses/streaming-events)
- 函数定义使用扁平的 `tools[]`，通过 `strict=false` 保留目录工具的可选参数。按完成快照中的输出顺序交付函数、完整参数和唯一的 `call_id`，回执使用同一 `call_id` 及 `function_call_output`。参数分片按输出索引关联，若有 `item_id` 也验证。参数完成事件与输出项完成事件须和最终快照一致，编排随后校验并执行。
- 同一协议、根路径和模型的后续请求在原位置回传已完成的输出项，包含助手正文、函数项和加密推理。优先从 `output_item.done` 读取完成的加密字段，合并两个快照中各自提供的摘要和其他字段，无摘要的项也会保留。响应 ID 不作为远端会话引用。 [OpenAI 推理指南](https://developers.openai.com/api/docs/guides/reasoning)
- `response.failed` 和 SSE `error` 转为远端错误，服务端不完整和取消分别为 `Incomplete` 与 `Terminated`，无完成帧的 EOF 转为协议错误。失败路径均不交付工具或回传上下文。

## Anthropic Messages

- 发送 `POST messages`，使用 `x-api-key` 及 `anthropic-version: 2023-06-01`。系统消息合并到顶层 `system`，函数声明使用 `input_schema`。默认输出上限为 8,192 Token。 [Messages API](https://platform.claude.com/docs/en/api/messages)
- 流按索引组装完整的有序内容块，接收正文、可见思考、签名、引用及工具参数增量。普通和流式均保留 `thinking`、仅有签名的思考块及 `redacted_thinking`。Anthropic 官方端点或 Claude 型号的思考块要求有非空签名。其他兼容网关允许返回无签名的思考块。配置的协议、实际端点和 Model ID 都相同时才原样回传。工具结果按调用顺序作为下一条 user 消息开头的 `tool_result` 块，失败结果带 `is_error=true`。 [SSE 事件](https://platform.claude.com/docs/en/build-with-claude/streaming)
- 收到合法的 `message_stop`，确认终止原因及整批工具的 ID 和对象参数后，才交付上下文和工具。输出截断、上下文窗口耗尽和拒绝分别报告不完整、上下文超限及终止。`pause_turn`、压缩续传和未支持的内容块报告暂不支持续传。输入、输出、缓存读取和缓存写入按累计字段取最后报告的值，缺失字段保留为空。

## Gemini GenerateContent

- 请求根路径包含 API 版本，例如 `https://generativelanguage.googleapis.com/v1beta/`。普通请求使用 `POST models/{model}:generateContent`，流式请求使用 `POST models/{model}:streamGenerateContent?alt=sse`。两种方式均使用 `x-goog-api-key`，可填模型名称或 `models/` 前缀形式。兼容网关的命名空间 ID（如 `provider/model`）作为一个路径段编码，斜杠写为 `%2F`。 [GenerateContent API](https://ai.google.dev/api/generate-content)
- 按顺序编码 `systemInstruction` 和 `contents`，函数声明使用 `functionDeclarations[].parametersJsonSchema`，沿用目录工具的可选参数。
- 按接收顺序保存候选 0 的原始 part。可见思考由 `thought=true` 的文本提供。签名保留在原 part 上，包括正文为空的签名 part。工具结果按原调用顺序放入同一条 user 消息的 `functionResponse`，提供函数名、结构化结果和原 ID。服务端未提供 ID 时，仅为本地执行分配编号，请求中省略 ID。缺少应有的签名、ID 重复或参数格式不合法时，整批失败。 [思考签名](https://ai.google.dev/gemini-api/docs/generate-content/thought-signatures) · [函数调用](https://ai.google.dev/gemini-api/docs/function-calling)
- 普通和流式使用相同的原生回传作用域。协议、实际端点或 Model ID 改变时，Gemini 回传历史的用户和助手可见文本，跳过不兼容的原生 part 与工具往返。
- 流式成功要求候选 0 给出 `STOP`，且 SSE 响应体完整结束。`STOP` 后接受用量等元数据和独立的签名尾部 part，保持其原位置。末尾的 `usageMetadata` 可带空候选或省略候选，输入、输出、缓存、思考、工具输入和总数按字段取最终报告值，一次交付。没有终止帧、部分事件、网络错误或异常终止时不交付工具和回传上下文。
- `MAX_TOKENS` 保留同一帧的可见部分并报不完整，安全拦截等报服务端终止，损坏的调用报协议错误。续传令牌、流式函数参数增量、持续执行的函数及应用未支持的输出类型报「暂不支持」。

## 展示工具 `show_data`

展示工具沿用同一套函数消息。查询响应附带 `data_ref` 和 `component_type` 后，助手可在本轮后续响应中调用：

```json
{"component_type":"model_list","data_refs":["data_01234567-89ab-cdef-0123-456789abcdef"],"limit":3}
```

工具成功返回 `{"ok":true,"data":{"displayed_rows":3,"truncated":false}}`，不把原始数据再发送一次。完整接收并校验该次流后，组件按 `tool_calls` 顺序插入该次响应已流出的正文之后；下次响应可继续 Markdown 或插入组件。不从 Markdown 或残缺的 SSE 分片解释组件指令。查询结果及引用校验见[原生数据组件](chat.md#原生数据组件)。

## 传输与取消

- 流每次收集都发起一次新请求，`LlmChunk.content` 和 `LlmChunk.reasoning` 分别携带正文及可见推理增量。编排在收集正常结束后执行已完成的工具批次。
- 普通响应和 SSE 响应体各限 8 MiB，每个 SSE 事件限 1 MiB。SSE 支持 LF、CRLF、CR 与多行 data，计入注释和未知字段。按严格 UTF-8 解码。超限、损坏 JSON、缺失必要结构或意外 EOF 都失败；部分文本不能算成功。
- 取消调用或提前结束收集都会取消 OkHttp Call（含等待响应头和读取体）；响应总会关闭。不吞 `CancellationException`，不把收集方异常包装为网络错误。
- `LlmException` 提供脱敏的失败类型。HTTP 保留状态码及可解析的非负 `Retry-After` 秒数；按需读取有界的 HTTP 错误体。不传播上游消息、原始异常或凭据。
- 针对 HTTP 400／413／422 至多查看 8 KiB 错误体，识别明确的上下文超限。声明工具或显式思考控制时，也识别 HTTP 400／422／501 中对应的参数拒绝。相同识别也用于内联错误。普通聊天从会话模式切换，服务端错误不触发自动重发。协议结构参考 [OpenAI Function Calling](https://developers.openai.com/api/docs/guides/function-calling)。
- **不重定向、不自动重试或重放。** 关闭 OkHttp 连接失败重试，并以 `isOneShot()` 阻止付费 POST 的 follow-up 重放。显式重试可能再次计费。
- 不记录认证头、请求体、提示词或回复，不添加可能暴露这些数据的日志拦截器。开发密钥不得进入 Git、资源、BuildConfig 或 APK，唯一的打包例外是[本机 Debug 会话预填](debug-release-coexistence.md#本机-debug-会话预填)。

## 测试

`OpenAiCompatibleClientTest`、`OpenAiResponsesClientTest`、`AnthropicMessagesClientTest` 和 `GeminiGenerateContentClientTest` 用 MockWebServer 与真实 OkHttp 验证请求和 SSE。原生协议沿用各自的 Koog 验证场景，检查终止、取消、禁止重放、用量以及签名和两批工具回传。[协议审计](llm-audit.md)记录兼容性矩阵、独立 SSE 轨迹和本轮验证范围。选测方式见[分级测试](testing.md#ai)。

### Koog 可行性验证

以下为历史验证记录。Koog 的生产接入暂缓，依赖继续只用于 JVM 复现。OpenAI Responses、Anthropic Messages 和 Gemini GenerateContent 已接入自研客户端。

截至 2026-12-01，验证使用已发布的 [Koog 1.4.0](https://github.com/JetBrains/koog/releases/tag/1.4.0) 客户端及 Ktor 3.3.3 的 OkHttp 引擎。原生 Gemini 客户端发布为 [`1.4.0-beta`](https://central.sonatype.com/artifact/ai.koog/prompt-executor-google-client/1.4.0-beta)。三种客户端均独立验收。以下运行结果来自 JVM MockWebServer 和请求体检查，线上模型、网关及设备端行为待验证。

| 协议 | 当时的验证状态 | 验收条件 |
| --- | --- | --- |
| OpenAI Chat Completions | 生产使用现有 `OpenAiCompatibleClient` | 新协议走独立入口，现有 URL、Bearer 认证、请求和历史继续按本页契约处理。 |
| Anthropic Messages | Koog 1.4.0 未通过 | 原样回传有签名和隐藏的推理块，校验 `message_stop`，并通过下述传输门槛。 |
| OpenAI Responses | Koog 1.4.0 普通响应和部分流式路径可用，未通过 | 在 `store=false` 时完整回传加密推理和工具上下文，验证已完成状态，能区分失败、不完整与服务端终止，并通过传输门槛。 |
| Gemini GenerateContent | Koog 1.4.0-beta 普通响应和部分流式路径可用，未通过 | 原样回传实际签名及所在 part，正确关联工具 ID、终止原因和尾部用量，验证认证传递，并通过传输门槛。 |

#### Anthropic Messages

- 已验证自定义根路径及模型 ID、认证头、普通和流式正文、用量、并行工具回执及普通响应的签名回传。Koog 类型可表达省略思考参数、显式预算和关闭，自适应方式与思考档位需按目标模型确认。
- `content_block_start` 没有传递 `thinking.signature`，`signature_delta` 未建模，流组装产生的 `ReasoningComplete.encrypted` 为空。工具回执构建需要签名。该问题已有 Issue，两个 PR 提供签名修复，另一个 PR 补了连续推理块边界及仅带签名的块。三个 PR 均未合并。 [#1959](https://github.com/JetBrains/koog/issues/1959) · [#2010](https://github.com/JetBrains/koog/pull/2010) · [#2241](https://github.com/JetBrains/koog/pull/2241) · [#2262](https://github.com/JetBrains/koog/pull/2262)
- 普通响应和 SSE 的 `redacted_thinking` 共用缺少该变体的 `AnthropicContent`，解码即失败。`message_delta` 提前发出 `End`，`message_stop` 仅记录日志，因而收到用量后立即 EOF 也会被接受。已核对最新发布版、默认分支及相关 PR 差异，未找到覆盖这两项的修复。 [Koog 1.4.0 Messages 源码](https://github.com/JetBrains/koog/tree/1.4.0/prompt/prompt-executor/prompt-executor-clients/prompt-executor-anthropic-client) · [Koog 默认分支快照](https://github.com/JetBrains/koog/tree/b1fb988fa8fed99556b056fa818e834b51bc19ff/prompt/prompt-executor/prompt-executor-clients/prompt-executor-anthropic-client) · [最小复现与 Issue 草稿](koog-anthropic-issue-drafts.md)

#### OpenAI Responses

- 普通和流式正文、流式推理摘要、输入／输出／总 Token 数已验证。发送 `store=false` 和 `include=["reasoning.encrypted_content"]`，支持省略 `reasoning` 或显式选择 `reasoning.effort`。两批工具调用覆盖首批并行、参数分片交错、按 `call_id` 回执和原顺序回传带摘要的加密推理项。 [OpenAI 推理指南](https://developers.openai.com/api/docs/guides/reasoning) · [Responses 流事件](https://developers.openai.com/api/reference/resources/responses/streaming-events)
- 普通响应保留仅包含 `encrypted_content` 的推理项，流式路径在摘要和正文都为空时丢弃该项。工具参数增量标识是 `item_id`，完成帧用 `call_id`。普通 SSE 文本能增量显示，`toMessageResponse()` 缺少最终文本项，后续历史需要验证正文完整性。输入／输出明细中的缓存及推理 Token 未映射。 [#2287](https://github.com/JetBrains/koog/issues/2287) · [#2291](https://github.com/JetBrains/koog/pull/2291) · [#2271](https://github.com/JetBrains/koog/issues/2271) · [#2272](https://github.com/JetBrains/koog/pull/2272) · [#2335](https://github.com/JetBrains/koog/pull/2335)
- `response.completed` 生成 `End`，其 `finishReason` 为空。`response.failed`、`response.incomplete`、内联 `error` 和首次收集中的 EOF 都以缺少 `End` 失败。相关 PR 仍开放，合入后须确认失败帧能阻止后续工具请求。 [#2314](https://github.com/JetBrains/koog/pull/2314) · [#2317](https://github.com/JetBrains/koog/pull/2317)

#### Gemini GenerateContent

- 原生 `generateContent` 与 `streamGenerateContent?alt=sse` 已验证。默认构造把 API Key 加进 `key` 查询参数，应用接入前需验证 `x-goog-api-key` 请求头与无凭据日志。已验证省略思考配置、显式 `thinkingLevel` 和预算零的编码。同帧用量保留输入、输出、总数、缓存和思考 Token。真实模型支持的档位及关闭方式另验。 [GenerateContent 参考](https://ai.google.dev/api/generate-content) · [Gemini 思考签名规则](https://docs.cloud.google.com/gemini-enterprise-agent-platform/models/thinking/thought-signatures)
- 两批工具可以组装匹配的回执，但 SSE 路径丢弃 `functionCall` 上的 `thoughtSignature`，请求构造随即用 fallback 替代。普通路径保留附在工具调用上的签名，却会重建服务端提供的调用 ID，并给原本无签名的并行调用补 fallback。生产验收要求签名、part 位置及调用关联都符合服务端契约。 [Koog Google 客户端源码](https://github.com/JetBrains/koog/tree/1.4.0/prompt/prompt-executor/prompt-executor-clients/prompt-executor-google-client) · [已合入的 #1601](https://github.com/JetBrains/koog/pull/1601) · [已合入的 #2303](https://github.com/JetBrains/koog/pull/2303)
- 首次收集遇 EOF、错误对象或损坏 JSON 会失败，`SAFETY` 等终止原因作为 `End` 交付。若用量晚于 `finishReason`，带空 `candidates` 的用量帧被忽略，省略 `candidates` 的用量帧会解码失败。

#### 传输与接入

- Responses 和 Gemini 共用的 `requireEndFrame()` 在 Flow 外保存结束状态。同一 Flow 首次成功、再次收集时若收到截断响应，会正常返回而缺少 `End`。接入时每次请求须独立校验终止，流完整成功后才执行整批工具。 [Koog 终止校验源码](https://github.com/JetBrains/koog/blob/1.4.0/prompt/prompt-model/src/commonMain/kotlin/ai/koog/prompt/streaming/StreamFrameFlowExt.kt)
- Responses 与 Gemini 的普通请求在等待响应头时可取消底层连接。SSE 收到首帧后取消也会释放连接。等待 SSE 响应头时，取消只结束收集协程，测试在 1 秒内未观察到 OkHttp 取消或连接释放。Ktor 3.3.3 在客户端作用域启动 SSE 会话，收集方取消等待时尚未拿到可关闭的会话。生产适配须覆盖这段取消窗口。 [Ktor SSE 会话源码](https://github.com/ktorio/ktor/blob/3.3.3/ktor-client/ktor-client-core/common/src/io/ktor/client/plugins/sse/builders.kt#L1170-L1202)
- 关闭连接失败重试仍允许 OkHttp 在 HTTP 503 + `Retry-After: 0` 时重放 POST。Responses 与 Gemini 的测试传输将请求体标记为 `isOneShot()`，验证普通和流式的 503、429、307 均只发一次，重定向保持关闭。生产适配须覆盖完整调用超时、响应大小限制和错误脱敏。Koog 会格式化 Prompt，并可能读取 HTTP 错误体，应用运行时不得启用可输出这些内容的日志后端。
- 生产集成按协议各自通过后推进。确认目标模型、工具回传、思考参数与终止行为，复用现有的无重放和响应大小限制，验证 Android 打包及设备发请求。已有验证中 Koog 原生 OkHttp 模块为 JVM 构件，在本项目选中 Koog Android 变体时出现 `NoClassDefFoundError: ai/koog/utils/io/Coroutines_jvmKt`。本次 Koog 依赖使用 `testImplementation`。 [选测命令](testing.md#ai)

Koog 可行性阶段的 JVM 定向验证共 51 项通过、0 失败、0 跳过。Anthropic 8 项、Responses 7 项、Gemini 8 项，现有 Chat Completions 和冒烟配置 28 项。`releaseRuntimeClasspath` 无 Koog 构件。

### 线上冒烟

`LlmLiveTest` 显式启用后发两次请求（普通响应和多轮流式），**可能计费**。逐字段优先读同名环境变量，缺失或空白回退仓库根的 `local.properties`。保留原有 `sdk.dir` 等配置，以下仅为占位示例：

```properties
LLM_TEST_BASE_URL=https://your-api.example.com/v1/
LLM_TEST_API_KEY=replace-with-your-key
LLM_TEST_MODEL_ID=your-service-model-id
```

```sh
./gradlew :app:testDebugUnitTest \
  --tests 'io.github.chenlongapps.modelatlas.ai.openai.LlmLiveTest' \
  -PllmLiveTest=true -PllmLiveProtocol=ANTHROPIC_MESSAGES --no-configuration-cache --no-daemon
```

`-PllmLiveProtocol` 可选择 `CHAT_COMPLETIONS`（默认）、`OPENAI_RESPONSES`、`ANTHROPIC_MESSAGES` 或 `GEMINI_GENERATE_CONTENT`。配置的 API 根路径、凭据和模型须与所选协议匹配。Gradle 参数只传开关和协议。未启用时不读配置、默认跳过；启用时缺配置失败，不复用任务缓存，核对报告 `skipped=0`。不要提交、分享或打包明文 `local.properties`（可用 `chmod 600 local.properties` 限制权限）。该文件仅供开发机测试，应用运行时不读取。
