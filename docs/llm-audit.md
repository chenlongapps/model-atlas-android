# LLM 多协议审计

审计基准为 2026-12-01 的 ModelAtlas 工作区，含已暂存的 Anthropic 与 Gemini 接入。对照 RikkaHub `master` 的 `6e709e04a27d89b6a223e7ed44181d49ce531003` 及相关历史修复，并以协议发行方文档核对请求、帧、原生数据和用量语义。ModelAtlas 的现行契约见[请求协议](llm-api.md)与[聊天与配置存储](chat.md)。[参考源码](https://github.com/rikkahub/rikkahub/tree/6e709e04a27d89b6a223e7ed44181d49ce531003/ai)

## 兼容性矩阵

下表是当前实现和本地覆盖。网关行列中的“支持”表示相应报文已通过测试，服务上线表现见[待验证与边界](#待验证与边界)。

| 维度 | Chat Completions | OpenAI Responses | Anthropic Messages | Gemini GenerateContent |
| --- | --- | --- | --- | --- |
| 路径及认证 | 根路径追加 `chat/completions`，Bearer Key | 追加 `responses`，Bearer Key，`store=false` | 追加 `messages`，`x-api-key`，固定 API 版本头 | `models/{id}:generateContent`／`streamGenerateContent?alt=sse`，`x-goog-api-key` |
| 参数和角色 | 有序指令、user/assistant/tool，官方已知推理模型使用 developer，其他使用 system。官方主机使用 `max_completion_tokens` 并请求尾部用量，通用网关沿用 `max_tokens`。思考参数由服务决定 | 有序 input，`max_output_tokens`，显式 `reasoning.effort` 和摘要，默认档位省略 | 顶层 system，合并同角色消息，已知模型走自适应、手动预算或关闭 | 顶层 systemInstruction，user/model content，已知 Gemini 3／4 使用 thinkingLevel，2.5 使用 thinkingBudget |
| 流结束及异常 | `[DONE]` 后交付，兼容有输出且缺 finish reason，拒绝部分帧、结束后内容、空流及旧式函数调用 | `response.completed` 与完成快照，按项及 part 校验分片。失败、不完整、取消和无终止 EOF 各有对应错误 | `message_start`、有序 block、`message_delta`、`message_stop`，接受 ping 和新增顶层事件，识别截断、拒绝及未支持续传 | 候选 0 发出 `STOP` 且 SSE 体正常结束，尾段可含用量和独立签名，不允许继续正文或新增调用 |
| 推理及无文字符号 | 支持 `reasoning_content`、`reasoning`、`reasoning_details`、Mistral thinking part。已知主机回传对应格式，密文只作为上下文 | 可见摘要、完整 reasoning 项及 `encrypted_content`，空摘要和仅密文项可回传，服务若返回明文 reasoning item，保存在原生上下文 | 保留 `thinking`、分片签名、空推理和 `redacted_thinking` 的独立块 | 保留 `thought=true`、签名独立 part 和原始原位载体，需要签名的首个函数调用缺签名时失败 |
| 工具 | JSON Schema 内嵌，按调用索引组装，`tool_call_id` 对应结果 | 扁平 Schema，`strict=false`，核对分片及完成项，用 `call_id` 回传有序 `function_call_output` | `input_schema`，拼接 `input_json_delta`，`tool_result` 排在 user 消息前且失败带 `is_error` | `parametersJsonSchema`，本地与服务 ID 分离，回执按原调用顺序放同一 user content。拒绝持续或分片函数参数 beta 扩展 |
| 原生历史 | 同端点和模型选择已知方言，通用网关发送标准字段 | 同端点和模型回传已完成输出项 | 同端点和模型回传完整有序 blocks | 普通与 SSE 共用同一作用域，原始 parts 和服务 ID 原位回传 |
| Token 计数 | 输入、输出、总数、缓存读／写及推理，兼容已知顶层缓存读取字段 | 输入、输出、总数、缓存读和推理 | 直接记录未缓存输入、输出、缓存读／写。实际提供 total 才读取 | prompt、candidate、total、缓存读、思考、工具输入各自读取 |

协议依据包括 OpenAI 的请求与流事件参考、Anthropic 的内容块与工具结果规则、Gemini 的 REST、思考与签名规则，以及 OpenRouter、DeepSeek、Mistral 自身的方言约定。[Chat Completions](https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create) · [Responses 请求](https://developers.openai.com/api/reference/resources/responses/methods/create) · [Responses 事件](https://developers.openai.com/api/reference/resources/responses/streaming-events) · [Claude SSE](https://platform.claude.com/docs/en/build-with-claude/streaming) · [Claude 思考](https://platform.claude.com/docs/en/build-with-claude/thinking) · [Gemini REST](https://ai.google.dev/api/generate-content) · [Gemini 签名](https://ai.google.dev/gemini-api/docs/generate-content/thought-signatures) · [OpenRouter 推理](https://openrouter.ai/docs/guides/best-practices/reasoning-tokens) · [DeepSeek 思考](https://api-docs.deepseek.com/guides/thinking_mode/) · [Mistral 思考](https://docs.mistral.ai/inference/conversations/reasoning)

## 发现及修复

严重程度依次为 P1（工具或历史数据完整性）、P2（请求兼容性、错误及统计）、P3（覆盖与维护）。审计未发现配置密钥外泄或客户端自动重放的证据。

| 优先级 | 基线问题和影响 | 修复与回归覆盖 |
| --- | --- | --- |
| P1 | Responses 将不同输出的摘要、正文合并后与终稿比对。交错时合法结果被拒，矛盾的参数分片及 `item.done` 可能随终稿工具进入执行环节 | 以输出索引、内容索引和可用的 item_id 校验，完成事件必须一致。密文与终稿摘要能同时保留。回放 `responses.sse`，以 `outOfOrderPartsCanWaitForTheirEarlierOutputSlot` 覆盖高索引先到，并以 `contradictoryFunctionSnapshotsNeverExposeCalls` 验证错误不交付工具 |
| P1 | 已存工具历史可跨来源重建。Responses 与 Anthropic 可发送旧调用和回执，旧 Chat 历史缺少来源无从判断 | 来源标识延伸到 Chat。编排在换协议、端点或模型，以及来源不明的旧记录上，改用可见文本。文件格式兼容旧 JSON。由 `restoredForeignToolHistoryReplaysOnlyVisibleText`、原生客户端往返和 Room 文件重开覆盖 |
| P1 | Anthropic 未识别块可被静默存入已完成历史，失败工具缺少原生失败标识 | 未支持的块与压缩续传作为已分类失败，失败回执发送 `is_error=true`，错误状态可随历史恢复。由 `failedToolsReplayWithIsErrorAndUnknownBlocksCannotBeCommitted` 覆盖 |
| P2 | Chat 扔掉推理原始字段、拒绝文本与结构化内容。DeepSeek、OpenRouter、Mistral 多轮受影响 | 保留来源与原生字段，按已知主机回传。按显式索引拼接片段，无索引块独立保留。相关测试验证 DeepSeek 回传、OpenRouter 安全占位与签名及 Mistral 同帧思考和首段正文 |
| P2 | Chat 官方用量未请求，输出上限使用已弃用字段，已知推理模型的指令角色仍走旧映射。可接受空 `[DONE]`，也可误将截断、过滤视为已完成 | 仅对已知 OpenAI 主机请求尾部用量并使用新版上限，按已知模型能力选择指令角色。严格区分完成标记、可见输出、终止原因和尾部元数据。由官方参数、空流、截断与结束后内容用例覆盖 |
| P2 | Gemini 拒绝 `STOP` 后独立签名，且 `MAX_TOKENS` 同帧正文被丢弃 | 只允许不附带可见正文和调用的签名尾部，仍需完整 EOF。先交付 `MAX_TOKENS` 帧的可见部分，再报截断。由 `gemini.sse` 和 `tokenLimitRetainsVisibleTailWithoutCommittingCalls` 覆盖 |
| P2 | SSE 仅接收 LF／CRLF，普通响应和 SSE 会替换无效 UTF-8，三个协议的累计限制口径各异 | 统一 UTF-8、CR／LF 分隔和 8 MiB 响应体字节上限。1 MiB 事件上限继续生效，注释也计入预算。由 `ServerSentEventsTest` 与 CR 字节分片回放覆盖。[SSE 标准](https://html.spec.whatwg.org/multipage/server-sent-events.html#parsing-an-event-stream) |
| P2 | Chat 丢失用量明细，编排未累计独立工具续轮 | 识别官方明细及网关缓存字段。每请求合并快照，整轮按独立请求求和，缺值和溢出留空。由 `openRouterPreservesIndexedDetailsAndExplicitCacheCounts` 和 `toolRoundUsageMergesSnapshotsAndSumsOnlyReportedCounts` 覆盖 |
| P2 | 历史搜索开启 IME 时，首次系统返回可连带关闭面板 | 面板窗口接管返回。IME 可见时先收键盘，再次返回才关闭。两项配置恢复测试改为核对已保存配置和实际编辑字段。由 API 37 的 `searchStaysAboveImeAndBackThenClosesSheet` 和配置恢复测试覆盖 |
| P2 | 已处于跟随状态时，长回复与历史项异步排版可使末项移出视口，流式正文留在屏外 | 跟随收集器对末项离开视口也重新定位，通过真实用户向上滚动退出跟随。由 `incomingTextKeepsBottomAnchorButDoesNotPullReaderFromOlderMessages` 和长回复阅读位置用例覆盖 |
| P3 | 原先的行内 SSE 用例零散，跨协议复杂轨迹缺少独立入口 | 四份独立的线级 SSE 轨迹通过真实 OkHttp 和协议分发重放，覆盖短网络分片、并发收集、签名、累积用量和截断。轨迹为自编合成数据 |

## RikkaHub 参考与取舍

- **Chat Completions。** 阅读 `ChatCompletionsAPI`、`ChatCompletionsStreamDecoder`、`ChatCompletionsContent` 与请求、用量测试。#2271 的 Mistral 内容同帧和 422 修复、#2137 的 null 占位与缓存字段回退均转为独立测试。官方请求字段与 DeepSeek／OpenRouter／Mistral 方言按各家文档核对。ModelAtlas 将回传限定在已知服务主机和原始来源，通用网关保留既有标准请求形状。[#2271](https://github.com/rikkahub/rikkahub/issues/2271) · [Mistral 修复](https://github.com/rikkahub/rikkahub/commit/d3ef8174) · [null 占位修复](https://github.com/rikkahub/rikkahub/commit/240deb5f) · [缓存计数修复](https://github.com/rikkahub/rikkahub/commit/9f7a7854)
- **Responses。** 阅读 `ResponseAPI`、`ResponseApiStreamDecoder` 及请求和 decoder 测试。#1948 指向网关缺 item_id 的情况，使用输出索引回退并由终稿补足身份。#1990 的 `strict=false` 已存在。#2181 的服务端已执行工具明细不走本地执行器，ModelAtlas 当前遇到未支持的服务端输出会拒绝提交。#1719 的 CPA/Codex 网关拒绝明文与密文并存，官方 Responses 允许两者出现在 reasoning item 中，故保留官方原生项，CPA/Codex 专用投影待目标网关实测。[#1948](https://github.com/rikkahub/rikkahub/pull/1948) · [#1990 修复](https://github.com/rikkahub/rikkahub/commit/a6dbb8cd) · [#2181](https://github.com/rikkahub/rikkahub/pull/2181) · [#1719](https://github.com/rikkahub/rikkahub/pull/1719)
- **Anthropic。** 阅读 `ClaudeProvider`、`ClaudeStreamDecoder`、`ClaudeThinkingReplayTest`、请求和 prompt cache 测试。#2308 原因包括连续思考合并、签名分片覆盖及 redacted block 丢失。ModelAtlas 原有按 block 组装覆盖这些情况，独立轨迹再次锁定空思考、遮蔽块和连续签名。RikkaHub 的长流程自动续跑涉及后续网络调用，当前产品将 `pause_turn` 和新型续跑保留为明确的未支持状态。[#2308](https://github.com/rikkahub/rikkahub/issues/2308) · [签名回传修复](https://github.com/rikkahub/rikkahub/commit/e1667163)
- **Gemini。** 阅读 `GoogleProvider`、`GoogleStreamDecoder`、`GoogleThoughtSignaturePartTest` 和请求、思考、混合工具测试。#2316 修复遇到独立签名时的尾部失败，后续提交增加真实轨迹校验。ModelAtlas 保留独立 part 原位，符合 Google 关于签名 part 不合并的要求。RikkaHub 的真实搜索续轮中，独立签名与 STOP 在同帧，ModelAtlas 另以合成轨迹验证签名落在 STOP 后的兼容场景。#2327 涉及 Vertex 与原生搜索混用，与当前 Gemini API Key 加客户端目录函数的产品范围不同。[#2316](https://github.com/rikkahub/rikkahub/issues/2316) · [独立签名修复](https://github.com/rikkahub/rikkahub/commit/2898c3de) · [轨迹补测](https://github.com/rikkahub/rikkahub/commit/14d60e44) · [#2327](https://github.com/rikkahub/rikkahub/issues/2327)
- **共有部分。** 对照 `StreamTraceReplayTest`、`UIMessage`、`UIMessagePart`、`MessageMetadata`、`StreamChunkHandler`、`Usage` 和多轮用量修复。ModelAtlas 的原生上下文与 UI 有序展示分别存取，省去把签名和加密字段绑定在 UI 块上的转换。用量保存 null 与零的区别，合并快照时无需用零猜缺失。ModelAtlas 继续要求明确的协议终点，网络关闭单独不能令工具可执行。无效工具参数按本地 Schema 返回结构化错误，应用不为服务端猜补参数。共享传输关闭重定向及重放，覆盖响应头前后的取消和错误脱敏。[RikkaHub 流轨迹](https://github.com/rikkahub/rikkahub/blob/6e709e04a27d89b6a223e7ed44181d49ce531003/ai/src/test/java/me/rerere/ai/provider/stream/StreamTraceReplayTest.kt) · [用量修复](https://github.com/rikkahub/rikkahub/commit/e7f2c04f)

共享传输现在负责四协议的字节限制，移除了 Anthropic 和 Gemini 的重复字符计数。Responses 用量直接复用字段解析，省去 JSON 往返转换。

上述代码与轨迹为独立实现。参考范围包括 RikkaHub 的行为、缺陷原因与测试方法，遵照其 AGPL-3.0 许可证处理参考材料。[RikkaHub 许可证](https://github.com/rikkahub/rikkahub/blob/master/LICENSE)

## 待验证与边界

- **真实 API 与网关。** 官方端点及目标网关的工具续轮、原生签名和用量待验证。优先覆核 OpenAI 官方尾部用量、Responses 加密无状态续轮和 CPA/Codex 混合明文项，DeepSeek／OpenRouter／Mistral 至少两轮原生推理回传，Anthropic 自适应及手动思考、Gemini 2.5 与 Gemini 3／4 的并行调用、缓存和签名。自定义网关可能要求额外头、专用路径或异构终止语义。 [线上冒烟](llm-api.md#线上冒烟)
- **协议扩展。** Chat Completions 仍委托服务端选择默认思考模式，未增加各网关专属推理参数或路由配置。Responses 原生明文 reasoning item 随上下文保留，目前可见推理显示官方摘要。Responses 和 Anthropic 的服务端工具、Gemini Vertex／Interactions、媒体与续传扩展，以及第三方端点别名之间的原生签名迁移，均需单独验收。当前应用执行本地目录工具和有界的正常工具续轮。
- **计数口径。** Anthropic 的 `input_tokens` 是直接报出的未缓存部分，缓存读写单列，Gemini 的候选 Token 与思考 Token 分列，OpenAI 的推理数可能已包含在输出数中。应用不据此计算费用或补造总数。当前用量汇总可由编排调用方读取。
- **设备范围。** 模拟器验证真实 Room、Android Keystore 和会话配置行为。生产 HTTPS、真机、厂商证书环境、远端统计、真实 TalkBack 与外接键盘滚动仍需要独立验证。

## 测试结果

- 基线 JVM 聊天／AI 用例通过。首批四个新轨迹在修复前有三个失败（Chat CR 分隔、Responses 交错、Gemini 签名尾段），Anthropic 签名轨迹通过。另单独复现了 Responses 高索引分片先到导致的顺序失败。其余问题通过源码与协议文档确认，并加入最终回归。
- JVM 最终执行 185 项，184 通过、0 失败、1 跳过（付费线上冒烟）。筛选 AI 全包、`ChatViewModelTest`、`AssistantMarkdownTest`，含四协议客户端、轨迹、Koog 对照、编排、历史、配置和目录工具。
- API 37 模拟器最终跑完 63 项，63 通过、0 失败、0 跳过。覆盖 `ChatScreenTest` 36 项、`ChatHistoryScreenTest` 5 项、`ChatHistoryDatabaseTest` 5 项、`KeystoreConfigTest` 5 项、`AppearanceBackupRulesTest` 2 项、`BenchmarkRankingDatabaseTest` 9 项、`ChatNavigationTest` 1 项。早期批次的配置断言和两段返回问题已复测。异步排版导致的阅读锚点失败在定向用例修复后，最终整批再验通过。
- 上述离线回归使用 MockWebServer 和测试凭据重放 SSE 轨迹。[独立轨迹文件](../app/src/test/resources/llm-traces)
- 2026-12-01 使用 CLIProxyAPI 和 `deepseek-ai/DeepSeek-V4.1-Flash-1017` 执行项目线上冒烟。首轮通过两项，Anthropic 的无签名思考块和 Gemini 的命名空间模型 ID 各导致一项失败。修复后二者均通过，四协议共 4 项通过、0 失败、0 跳过。每项覆盖普通响应、流式续轮和结束标识，Gemini 使用 `/v1beta/`，其他协议使用 `/v1/`。本轮 JVM 回归覆盖 AI 包及 `ChatViewModelTest`，182 项通过、0 失败、1 跳过（待单独执行的线上用例）。[协议约定](llm-api.md)
