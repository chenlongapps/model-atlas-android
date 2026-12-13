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

四个协议客户端使用 MockWebServer 和真实 OkHttp 验证请求与 SSE，覆盖终止、取消、防重放、用量、签名和两批工具回传。用例与命令见[分级测试](testing.md#ai)，兼容性矩阵和轨迹验证见[协议审计](llm-audit.md)。

### Koog 可行性验证

生产使用自研客户端。Koog 仅用于 JVM 复现，评估版本、阻塞问题和测试结果见[历史验证记录](archive/koog-evaluation.md)。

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

`-PllmLiveProtocol` 可选择 `CHAT_COMPLETIONS`（默认）、`OPENAI_RESPONSES`、`ANTHROPIC_MESSAGES` 或 `GEMINI_GENERATE_CONTENT`。配置的 API 根路径、凭据和模型须与所选协议匹配。Gradle 参数只传开关和协议。未启用时不读配置、默认跳过；启用时缺配置失败，不复用任务缓存，核对报告 `skipped=0`。不要提交、分享或打包明文 `local.properties`（可用 `chmod 600 local.properties` 限制权限）。应用运行时不读取该文件。该文件中三项配置齐全时，构建会把凭据写入 [Debug 预填资产](debug-release-coexistence.md#本机-debug-会话预填)，勿分享该 APK 或中间产物。
