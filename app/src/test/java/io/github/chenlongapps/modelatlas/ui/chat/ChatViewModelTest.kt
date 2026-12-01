package io.github.chenlongapps.modelatlas.ui.chat

import androidx.lifecycle.ViewModelStore
import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatError
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import io.github.chenlongapps.modelatlas.ai.ChatToolActivity
import io.github.chenlongapps.modelatlas.ai.ChatToolStatus
import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatOrchestrator
import io.github.chenlongapps.modelatlas.ai.tools.FakeToolCatalog
import io.github.chenlongapps.modelatlas.ai.tools.catalogExecutor
import io.github.chenlongapps.modelatlas.ai.tools.ToolExecutor
import io.github.chenlongapps.modelatlas.ai.tools.ToolRegistry
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmConfigField
import io.github.chenlongapps.modelatlas.ai.LlmConfigField.API_KEY
import io.github.chenlongapps.modelatlas.ai.LlmConfigField.BASE_URL
import io.github.chenlongapps.modelatlas.ai.LlmConfigField.MODEL_ID
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmReasoningEffort
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.LlmUsage
import io.github.chenlongapps.modelatlas.ai.config.ConfigFailure
import io.github.chenlongapps.modelatlas.ai.config.ConfigStorageException
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigPrefill
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigRepository
import io.github.chenlongapps.modelatlas.ai.history.ChatHistoryRepository
import io.github.chenlongapps.modelatlas.ai.history.ChatHistoryTurn
import io.github.chenlongapps.modelatlas.ai.history.ChatScrollPosition
import io.github.chenlongapps.modelatlas.ai.history.ChatSession
import io.github.chenlongapps.modelatlas.ai.history.ChatSessionSummary
import io.github.chenlongapps.modelatlas.testing.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.InstantSource
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val store = ViewModelStore()
    private val client = FakeClient()
    private val configs = FakeConfigs()
    private val history = MemoryHistory()
    private fun TestScope.create(
        configured: Boolean = true,
        executor: ToolExecutor = ToolExecutor(ToolRegistry(emptySet()), Dispatchers.Unconfined),
        prefill: LlmConfigPrefill = LlmConfigPrefill { null },
        clock: Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
    ) = ChatViewModel(ChatOrchestrator(client, executor, clock), configs, prefill, history, clock).also {
        store.put("chat", it)
        runCurrent()
        if (configured) configure(it)
    }
    @After fun close() = store.clear()

    @Test fun sendAndMultiTurnContextAreOrderedAndOnlyCollectedOnce() = runTest {
        val vm = create()
        vm.setInput(" 第一问\n第二行 ")
        vm.send()
        assertEquals("", vm.uiState.value.input)
        assertTrue(vm.uiState.value.isGenerating)
        runCurrent()
        assertEquals(listOf(LlmMessage(LlmRole.USER, "第一问\n第二行")), client.requests.single().messages.drop(1))
        val turns = vm.uiState.value.turns
        client.delta("你"); client.delta("好\n世界")
        runCurrent()
        assertSame(turns, vm.uiState.value.turns)
        assertEquals("你好\n世界", turns.single().reply.value.text)
        assertEquals(ChatReplyStatus.STREAMING, turns.single().reply.value.status)
        client.finish()
        advanceUntilIdle()
        assertEquals(ChatReplyStatus.COMPLETE, turns.single().reply.value.status)
        vm.setInput("下一问"); vm.send(); runCurrent()
        assertEquals(listOf(
            LlmMessage(LlmRole.USER, "第一问\n第二行"),
            LlmMessage(LlmRole.ASSISTANT, "你好\n世界"),
            LlmMessage(LlmRole.USER, "下一问"),
        ), client.requests.last().messages.drop(1))
        assertEquals(2, client.requests.size)
        client.finish(); advanceUntilIdle()
    }

    @Test fun thinkingRejectionFailsCurrentReplyWithoutChangingConfigOrResending() = runTest {
        configs.saved = LlmConfig("https://example.test/v1", "test-key", "provider/alias",
            reasoningEffort = LlmReasoningEffort.HIGH)
        val vm = create(configured = false)
        send(vm)
        client.channel.close(LlmException.ThinkingRejected())
        advanceUntilIdle()
        assertEquals(ChatReplyStatus.FAILED, reply(vm).status)
        assertEquals(ChatError.THINKING_REJECTED, reply(vm).error)
        assertEquals(1, client.requests.size)
        assertEquals(0, configs.saves)
        vm.openConfig()
        assertEquals(LlmReasoningEffort.HIGH, vm.uiState.value.configDraft?.reasoningEffort)
    }

    @Test fun switchingToPlainChatAfterRejectionRequiresAnExplicitRetry() = runTest {
        val vm = create(executor = catalogExecutor(FakeToolCatalog()))
        send(vm)
        assertTrue(client.requests.single().tools.isNotEmpty())
        client.channel.close(LlmException.ToolsUnsupported())
        runCurrent()
        assertEquals(ChatError.TOOLS_UNSUPPORTED, reply(vm).error)
        vm.usePlainChat()
        runCurrent()
        assertFalse(vm.uiState.value.catalogToolsEnabled)
        assertEquals(1, client.requests.size)
        vm.retry()
        runCurrent()
        assertTrue(client.requests.last().tools.isEmpty())
        assertEquals(listOf(LlmRole.SYSTEM, LlmRole.USER), client.requests.last().messages.map { it.role })
        client.delta("普通回复")
        client.finish()
        runCurrent()
        assertEquals("普通回复", reply(vm).text)
        assertEquals(ChatReplyStatus.COMPLETE, reply(vm).status)
        assertEquals(1, vm.uiState.value.turns.size)
    }

    @Test fun nativeBlocksAreOrderedStableAndKeptOnStopButReferencesExpireOnRetry() = runTest {
        val catalog = FakeToolCatalog()
        val vm = create(executor = catalogExecutor(catalog))
        send(vm)
        client.channel.send(LlmChunk(reasoning = "先检查目录"))
        client.channel.send(LlmChunk(content = "查询前言"))
        client.call(LlmToolCall("query", "search_models", """{"limit":1}"""))
        runCurrent()
        val prefix = reply(vm).blocks
        val reasoning = prefix[0] as ChatContentBlock.Reasoning
        assertEquals("先检查目录", reasoning.text)
        assertNull(reasoning.startedAt)
        assertNotNull(reasoning.durationMillis)
        assertEquals(ChatContentBlock.Markdown("查询前言"), prefix[1])
        assertEquals("query", (prefix[2] as ChatToolActivity).callId)
        val dataRef = Json.parseToJsonElement(client.requests.last().messages.last().content!!)
            .jsonObject.getValue("data_ref").jsonPrimitive.content
        val show = LlmToolCall("show", "show_data", """{"component_type":"model_list","data_refs":["$dataRef"]}""")
        client.delta("引言")
        client.channel.send(LlmChunk(finishReason = "tool_calls", toolCalls = listOf(show)))
        runCurrent()
        assertEquals(prefix + ChatContentBlock.Markdown("引言"), reply(vm).blocks)
        client.finish()
        runCurrent()
        val firstBlocks = reply(vm).blocks
        assertEquals(6, firstBlocks.size)
        assertEquals(show, (firstBlocks[4] as ChatToolActivity).call)
        assertTrue(firstBlocks[5] is ChatContentBlock.Data)
        client.channel.send(LlmChunk(reasoning = "比较结果", content = "中间"))
        client.call(show.copy(id = "show-again"))
        runCurrent()
        val secondBlocks = reply(vm).blocks
        assertEquals(ChatContentBlock.Reasoning("比较结果"), secondBlocks[6])
        assertEquals(ChatContentBlock.Markdown("中间"), secondBlocks[7])
        assertTrue(secondBlocks[9] is ChatContentBlock.Data)
        assertSame(firstBlocks[5], secondBlocks[5])
        client.delta("结尾")
        runCurrent()
        assertEquals(ChatContentBlock.Markdown("结尾"), reply(vm).blocks.last())
        assertSame(secondBlocks[9], reply(vm).blocks[9])
        val tools = reply(vm).blocks.filterIsInstance<ChatToolActivity>()
        assertEquals(listOf("query"), tools.filter { it.visible }.map { it.callId })
        assertEquals(listOf("query", "show", "show-again"), tools.map { it.callId })
        assertEquals(show, tools[1].call)
        assertTrue(tools.first().resultContent.orEmpty().contains(dataRef))
        assertEquals(1, catalog.searches)

        vm.stop(); runCurrent()
        assertEquals(11, reply(vm).blocks.size)
        assertEquals(ChatReplyStatus.STOPPED, reply(vm).status)
        vm.retry(); runCurrent()
        assertTrue(reply(vm).blocks.isEmpty())
        client.call(show)
        runCurrent()
        assertTrue(client.requests.last().messages.last().content!!.contains("invalid_data_reference"))
        client.delta("文字回退")
        client.finish()
        runCurrent()
        assertEquals(ChatToolStatus.FAILED, reply(vm).blocks.filterIsInstance<ChatToolActivity>().single().status)
        assertEquals("文字回退", reply(vm).text)
        assertEquals(1, vm.uiState.value.turns.size)
    }

    @Test fun outOfOrderToolsUpdateTheMatchingRowAndStopCancelsAllPendingRows() = runTest {
        val cancelled = CompletableDeferred<Unit>()
        val catalog = FakeToolCatalog().apply {
            search = {
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
        }
        val vm = create(executor = catalogExecutor(catalog))
        send(vm)
        client.channel.send(LlmChunk(finishReason = "tool_calls", toolCalls = listOf(
            LlmToolCall("search", "search_models", "{}"),
            LlmToolCall("detail", "get_model_detail", """{"id":"deepseek/v3"}"""),
            LlmToolCall("another-search", "search_models", """{"query":"different"}"""),
        )))
        client.finish()
        runCurrent()
        assertEquals(listOf("search", "detail", "another-search"), reply(vm).blocks.filterIsInstance<ChatToolActivity>().map { it.callId })
        assertEquals(listOf(ChatToolStatus.RUNNING, ChatToolStatus.SUCCEEDED, ChatToolStatus.RUNNING),
            reply(vm).blocks.filterIsInstance<ChatToolActivity>().map { it.status })

        vm.stop()
        runCurrent()
        assertTrue(cancelled.isCompleted)
        assertEquals(ChatReplyStatus.STOPPED, reply(vm).status)
        assertEquals(listOf(ChatToolStatus.CANCELLED, ChatToolStatus.SUCCEEDED, ChatToolStatus.CANCELLED),
            reply(vm).blocks.filterIsInstance<ChatToolActivity>().map { it.status })
        assertEquals(1, client.requests.size)
    }

    @Test fun emptyDeltasFinishAndUsageDoNotCompleteUntilFlowEnds() = runTest {
        val vm = create(); send(vm)
        client.channel.send(LlmChunk())
        client.channel.send(LlmChunk(finishReason = "stop"))
        client.channel.send(LlmChunk(usage = LlmUsage(1, 0, 1)))
        runCurrent()
        assertTrue(vm.uiState.value.isGenerating)
        assertEquals(ChatReplyStatus.WAITING, reply(vm).status)
        client.finish(); advanceUntilIdle()
        assertFalse(vm.uiState.value.isGenerating)
        assertEquals(ChatReplyStatus.COMPLETE, reply(vm).status)
        assertEquals("", reply(vm).text)
        assertEquals("stop", reply(vm).finishReason)
    }

    @Test fun failedPartialResponseIsRetainedAndExplicitRetryReplacesItWithoutDuplicateUser() = runTest {
        val firstTime = Instant.parse("2026-10-19T00:00:00Z")
        var now = firstTime
        val vm = create(clock = InstantSource { now }.withZone(ZoneOffset.UTC)); send(vm)
        client.delta("部分"); runCurrent()
        client.channel.close(LlmException.Protocol()); advanceUntilIdle()
        assertEquals(ChatReplyStatus.FAILED, reply(vm).status)
        assertEquals("部分", reply(vm).text)
        assertEquals(ChatError.PROTOCOL, reply(vm).error)
        assertEquals(0, client.active)
        assertEquals(1, client.requests.size)
        val turn = vm.uiState.value.turns.single()
        now = firstTime.plusSeconds(60)
        vm.retry(); runCurrent()
        assertSame(turn, vm.uiState.value.turns.single())
        assertEquals("", reply(vm).text)
        val first = client.requests.first()
        val retry = client.requests.last()
        assertEquals(first.messages.drop(1), retry.messages.drop(1))
        assertEquals(first.tools, retry.tools)
        assertEquals(listOf(firstTime, now), listOf(first, retry).map { request ->
            val system = request.messages.first()
            assertEquals(LlmRole.SYSTEM, system.role)
            OffsetDateTime.parse(system.content.orEmpty().substringAfterLast(": ")).toInstant()
        })
        client.delta("新回复"); client.finish(); advanceUntilIdle()
        assertEquals("新回复", reply(vm).text)
        assertEquals(ChatReplyStatus.COMPLETE, reply(vm).status)
    }

    @Test fun cancellationRetainsPartialTextAndReleasesCollectorBeforeNextSend() = runTest {
        val vm = create(); send(vm)
        client.delta("部分"); runCurrent()
        client.channel.send(LlmChunk(reasoning = "进一步核对")); runCurrent()
        vm.stop(); advanceUntilIdle()
        assertEquals(0, client.active)
        assertEquals(1, client.released)
        assertEquals(ChatReplyStatus.STOPPED, reply(vm).status)
        assertEquals("部分", reply(vm).text)
        assertNull(reply(vm).error)
        val reasoning = reply(vm).blocks.last() as ChatContentBlock.Reasoning
        assertTrue(reasoning.interrupted)
        assertNull(reasoning.startedAt)
        assertNotNull(reasoning.durationMillis)
        vm.setInput("新问题"); vm.send(); runCurrent()
        assertEquals(listOf(LlmMessage(LlmRole.USER, "新问题")), client.requests.last().messages.drop(1))
        client.finish(); advanceUntilIdle()
    }

    @Test fun cancellationBeforeCoroutineStartsDoesNotLeaveGeneratingStuck() = runTest {
        val vm = create()
        vm.setInput("hello"); vm.send(); vm.stop()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isGenerating)
        assertEquals(ChatReplyStatus.STOPPED, reply(vm).status)
        assertEquals(0, client.requests.size)
        vm.retry(); runCurrent()
        assertEquals(1, client.requests.size)
        client.finish(); advanceUntilIdle()
    }

    @Test fun coldStartBeginsNewChatAndHistoryOpensSavedSessionWithTurnsDraftScrollAndReasoning() = runTest {
        val vm = create()
        assertTrue(vm.uiState.value.history.isEmpty())
        val startingKey = vm.uiState.value.conversationKey
        send(vm, "首条问题\n完整原文")
        val firstId = requireNotNull(vm.uiState.value.conversationId)
        assertEquals(startingKey, vm.uiState.value.conversationKey)
        client.channel.send(LlmChunk(reasoning = "推理一"))
        client.channel.send(LlmChunk(reasoning = "、推理二", content = "正文"))
        client.finish(); runCurrent()
        send(vm, "追问")
        client.delta("第二轮回复"); client.finish(); runCurrent()
        val anchor = ChatScrollPosition(index = 1, offset = 17, followLatest = false)
        vm.setInput("未发送的草稿")
        vm.saveScroll(startingKey, anchor)
        vm.flushHistory()
        runCurrent()
        assertEquals(listOf("首条问题"), vm.uiState.value.history.map(ChatSessionSummary::title))
        // 冷启动不读取上次选中的会话，从欢迎页开始。
        val restarted = create(false)
        assertNull(restarted.uiState.value.conversationId)
        assertTrue(restarted.uiState.value.turns.isEmpty())
        assertEquals("", restarted.uiState.value.input)
        assertEquals(listOf(firstId), restarted.uiState.value.history.map(ChatSessionSummary::id))
        // 历史会话仍可显式打开并恢复草稿、位置、消息和推理。
        restarted.selectConversation(firstId)
        runCurrent()
        assertEquals(firstId, restarted.uiState.value.conversationId)
        assertEquals("未发送的草稿", restarted.uiState.value.input)
        assertEquals(anchor, restarted.uiState.value.scroll)
        val turns = restarted.uiState.value.turns
        assertEquals(listOf("首条问题\n完整原文", "追问"), turns.map(ChatTurn::user))
        val blocks = turns.first().reply.value.blocks
        val reasoning = blocks.first() as ChatContentBlock.Reasoning
        assertEquals("推理一、推理二", reasoning.text)
        assertNull(reasoning.startedAt)
        assertNotNull(reasoning.durationMillis)
        assertEquals(ChatContentBlock.Markdown("正文"), blocks[1])
        assertEquals(2, blocks.size)
        assertEquals("第二轮回复", turns.last().reply.value.text)
        assertEquals(2, client.requests.size)
    }

    @Test fun returningToThePreviousSessionStopsOnlyTheOutgoingGenerationAndDeletionStaysFinal() = runTest {
        val vm = create()
        send(vm, "first")
        val first = requireNotNull(vm.uiState.value.conversationId)
        client.delta("original"); client.finish(); runCurrent()
        vm.startNewChat()
        send(vm, "second")
        val second = requireNotNull(vm.uiState.value.conversationId)
        vm.setInput("second draft")
        client.delta("second partial")
        runCurrent()
        vm.selectConversation(first)
        runCurrent()
        assertEquals(0, client.active)
        assertEquals("original", reply(vm).text)
        assertEquals("", vm.uiState.value.input)
        vm.selectConversation(second)
        runCurrent()
        assertEquals("second draft", vm.uiState.value.input)
        assertEquals("second partial", reply(vm).text)
        assertEquals(ChatReplyStatus.STOPPED, reply(vm).status)
        vm.retry(); runCurrent()
        vm.deleteConversation(second)
        advanceUntilIdle()
        assertNull(vm.uiState.value.conversationId)
        assertEquals(listOf(first), vm.uiState.value.history.map(ChatSessionSummary::id))
        assertEquals(0, client.active)
        assertFalse(history.sessions.containsKey(second))
    }

    @Test fun streamCheckpointsCoalesceAndStoppingWhileInsertIsPendingStillSavesStoppedTurn() = runTest {
        val vm = create()
        history.insertGate = CompletableDeferred()
        send(vm)
        assertTrue(client.requests.isEmpty())
        vm.stop()
        history.insertGate?.complete(Unit)
        runCurrent()
        val id = requireNotNull(vm.uiState.value.conversationId)
        assertEquals(ChatReplyStatus.STOPPED, history.sessions.getValue(id).turns.single().reply.status)
        assertTrue(client.requests.isEmpty())
        vm.retry(); runCurrent()
        val checkpointsBeforeStream = history.checkpoints
        repeat(12) { client.delta("a"); runCurrent() }
        assertEquals(checkpointsBeforeStream, history.checkpoints)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(checkpointsBeforeStream + 1, history.checkpoints)
        client.delta("tail"); runCurrent()
        vm.stop(); runCurrent()
        val stored = history.sessions.getValue(id).turns.single().reply
        assertEquals(ChatReplyStatus.STOPPED, stored.status)
        assertEquals("aaaaaaaaaaaatail", stored.text)
    }

    @Test fun failedFirstWriteKeepsDraftAndDoesNotStartNetwork() = runTest {
        val vm = create()
        history.failInsert = true
        send(vm, "retry by sending again")
        assertEquals("retry by sending again", vm.uiState.value.input)
        assertNull(vm.uiState.value.conversationId)
        assertTrue(vm.uiState.value.historyError)
        assertTrue(vm.uiState.value.turns.isEmpty())
        assertTrue(client.requests.isEmpty())
        history.failInsert = false
        vm.send(); runCurrent()
        assertEquals(1, client.requests.size)
        client.finish(); advanceUntilIdle()
    }

    @Test fun newChatCancelsGenerationAndSendsWithoutPreviousContext() = runTest {
        val vm = create()
        vm.openConfig()
        vm.editCatalogTools(false)
        vm.applyConfig()
        send(vm, "上一聊天的问题")
        client.delta("已完成的回复")
        client.finish()
        runCurrent()
        send(vm, "上一聊天的追问")
        client.delta("仍在生成的回复")
        runCurrent()
        vm.setInput("未发送的草稿")

        vm.startNewChat()
        assertTrue(vm.uiState.value.turns.isEmpty())
        assertEquals("", vm.uiState.value.input)
        runCurrent()
        assertEquals(0, client.active)
        assertEquals(2, client.released)
        assertEquals(2, client.requests.size)
        assertEquals("model", vm.uiState.value.modelId)
        assertFalse(vm.uiState.value.catalogToolsEnabled)
        assertEquals(1, configs.saves)

        send(vm, "新聊天的问题")
        assertEquals(listOf(LlmMessage(LlmRole.USER, "新聊天的问题")), client.requests.last().messages.drop(1))
        client.finish()
        runCurrent()
    }

    @Test fun viewModelClearingCancelsRequestAndFreesResources() = runTest {
        val vm = create(); send(vm)
        val id = requireNotNull(vm.uiState.value.conversationId)
        val anchor = ChatScrollPosition(1, 21, followLatest = false)
        client.delta("still visible")
        runCurrent()
        vm.setInput("draft after clearing")
        vm.saveScroll(vm.uiState.value.conversationKey, anchor)
        store.clear(); advanceUntilIdle()
        assertEquals(0, client.active)
        assertEquals(1, client.released)
        assertEquals(ChatReplyStatus.STOPPED, reply(vm).status)
        val durable = history.sessions.getValue(id)
        assertEquals("draft after clearing", durable.input)
        assertEquals(anchor, durable.scroll)
        assertEquals(ChatReplyStatus.STOPPED, durable.turns.single().reply.status)
        assertEquals("still visible", durable.turns.single().reply.text)
    }

    @Test fun duplicateSendAndRetryWhileGeneratingAreIgnoredWithoutLosingDraft() = runTest {
        val vm = create(); send(vm)
        vm.setInput("next")
        repeat(4) { vm.send(); vm.retry(); vm.openConfig() }
        runCurrent()
        assertEquals(1, client.requests.size)
        assertEquals(1, vm.uiState.value.turns.size)
        assertEquals("next", vm.uiState.value.input)
        assertNull(vm.uiState.value.configDraft)
        client.finish(); advanceUntilIdle()
        vm.retry(); runCurrent()
        assertEquals(1, client.requests.size)
    }

    @Test fun whitespaceAndMissingConfigurationNeverRequest() = runTest {
        val vm = create(false)
        vm.setInput("hello"); vm.send(); runCurrent()
        assertEquals("hello", vm.uiState.value.input)
        assertTrue(vm.uiState.value.turns.isEmpty())
        configure(vm)
        vm.setInput(" \n\t "); vm.send(); runCurrent()
        assertEquals(0, client.requests.size)
        assertTrue(vm.uiState.value.turns.isEmpty())
    }

    @Test fun suggestionSendsOnceFromEmptyConversationAndPreservesManualDraft() = runTest {
        val vm = create(false)
        vm.setInput("handwritten")
        vm.sendSuggestion("not configured")
        configure(vm)
        vm.openConfig()
        vm.sendSuggestion("config panel is open")
        vm.dismissConfig()
        vm.sendSuggestion(" \n ")
        assertTrue(vm.uiState.value.turns.isEmpty())
        assertTrue(client.requests.isEmpty())

        vm.sendSuggestion(" 示例问题 ")
        vm.sendSuggestion("second tap")
        runCurrent()
        assertEquals(listOf(LlmMessage(LlmRole.USER, "示例问题")), client.requests.single().messages.drop(1))
        assertEquals("示例问题", vm.uiState.value.turns.single().user)
        assertEquals("handwritten", vm.uiState.value.input)
        client.finish(); advanceUntilIdle()
        vm.sendSuggestion("stale click")
        runCurrent()
        assertEquals(1, client.requests.size)
    }

    @Test fun invalidConfigurationIsRejectedBeforeAnyRequestWithSameClientRules() = runTest {
        val vm = create(false)
        val invalid: List<Pair<Triple<String, String, String>, LlmConfigField>> = listOf(
            Triple("", "key", "model") to BASE_URL,
            Triple("http://example.com/v1", "key", "model") to BASE_URL,
            Triple("https://user:pass@example.com/", "key", "model") to BASE_URL,
            Triple("https://example.com/?key=x", "key", "model") to BASE_URL,
            Triple("https://example.com/#x", "key", "model") to BASE_URL,
            Triple("https://example.com/", "key\nheader", "model") to API_KEY,
            Triple("https://example.com/", " ", "model") to API_KEY,
            Triple("https://example.com/", "key", " ") to MODEL_ID,
        )
        invalid.forEach { (input, field) ->
            val (url, key, model) = input
            vm.openConfig(); vm.editConfig(url, key, model); vm.applyConfig()
            assertEquals(setOf(field), vm.uiState.value.configDraft!!.invalidFields)
            assertNull(vm.uiState.value.modelId)
            vm.setInput("hello"); vm.send(); runCurrent()
        }
        assertEquals(0, client.requests.size)
        assertFalse(ChatConfigDraft("url", "secret", "model").toString().contains("secret"))
    }

    @Test fun invalidFieldsClearIndividuallyWithoutSavingOrSending() = runTest {
        val vm = create(false)
        vm.openConfig()
        vm.applyConfig()
        assertEquals(setOf(BASE_URL, API_KEY, MODEL_ID), vm.uiState.value.configDraft!!.invalidFields)
        vm.editConfig("https://example.test/api", "", "")
        assertEquals(setOf(API_KEY, MODEL_ID), vm.uiState.value.configDraft!!.invalidFields)
        vm.editConfig("https://example.test/api", "test-key", "")
        assertEquals(setOf(MODEL_ID), vm.uiState.value.configDraft!!.invalidFields)
        vm.editConfig("https://example.test/api", "test-key", "model")
        assertTrue(vm.uiState.value.configDraft!!.invalidFields.isEmpty())
        assertNull(vm.uiState.value.modelId)
        assertEquals(0, client.requests.size)
    }

    @Test fun onlyAppliedConfigurationIsPersistedAndChangingItStartsNewConversation() = runTest {
        val vm = create(); send(vm); client.finish(); advanceUntilIdle()
        val turns = vm.uiState.value.turns
        vm.openConfig(); vm.editConfig(" https://example.test/custom/root ", "test-key", " model ")
        assertFalse(vm.uiState.value.configDraft!!.changed)
        vm.applyConfig(); runCurrent()
        assertSame(turns, vm.uiState.value.turns)
        vm.openConfig(); vm.editConfig("https://other.example/api", "new-secret", "new-model"); vm.dismissConfig()
        assertEquals("model", vm.uiState.value.modelId)
        vm.openConfig(); vm.editConfig("https://other.example/api", "new-secret", "new-model")
        assertTrue(vm.uiState.value.configDraft!!.changed)
        vm.applyConfig(); runCurrent()
        assertTrue(vm.uiState.value.turns.isEmpty())
        assertEquals("new-model", vm.uiState.value.modelId)
        assertEquals(1, client.requests.size)
        val fresh = create(false)
        assertEquals("new-model", fresh.uiState.value.modelId)
        assertTrue(fresh.uiState.value.turns.isEmpty())
    }

    @Test fun prefillRemainsEditableAndOnlyApplyCommitsItAlongsideToolPreference() = runTest {
        val prefill = LlmConfig("https://prefill.example.test/v1/", "prefill-key", "prefill-model")
        val vm = create(configured = false, prefill = LlmConfigPrefill { prefill })
        assertNull(vm.uiState.value.configDraft)
        assertFalse(vm.uiState.value.configurationReady)
        vm.setInput("hello"); vm.send(); runCurrent()
        vm.openConfig()
        requireNotNull(vm.uiState.value.configDraft).let { draft ->
            assertEquals(prefill.baseUrl, draft.baseUrl)
            assertEquals(prefill.apiKey, draft.apiKey)
            assertEquals(prefill.modelId, draft.modelId)
        }
        vm.editConfig(prefill.baseUrl, prefill.apiKey, "discarded-model")
        vm.dismissConfig()
        assertEquals(0, configs.saves)
        vm.openConfig()
        assertEquals(prefill.modelId, vm.uiState.value.configDraft!!.modelId)
        vm.editCatalogTools(false)
        vm.applyConfig(); runCurrent()
        assertEquals(1, configs.saves)
        assertEquals(prefill.modelId, configs.saved?.modelId)
        assertTrue(vm.uiState.value.configurationReady)
        assertFalse(vm.uiState.value.catalogToolsEnabled)
        assertTrue(client.requests.isEmpty())
    }

    @Test fun savedConfigurationTakesPrecedenceOverPackagedPrefill() = runTest {
        configs.saved = LlmConfig("https://saved.example.test/v1/", "saved-key", "saved-model")
        val vm = create(configured = false, prefill = LlmConfigPrefill { error("Unexpected prefill read") })
        vm.openConfig()
        assertEquals("saved-model", vm.uiState.value.modelId)
        assertEquals("saved-key", vm.uiState.value.configDraft?.apiKey)
        assertEquals(0, configs.saves)
        assertTrue(client.requests.isEmpty())
    }

    @Test fun failedAndStoppedTurnsAreExcludedWhileEarlierCompletedPairsRemain() = runTest {
        val vm = create(); send(vm, "ok"); client.delta("answer"); client.finish(); advanceUntilIdle()
        send(vm, "failed"); client.channel.close(LlmException.Network()); advanceUntilIdle()
        send(vm, "stopped"); vm.stop(); advanceUntilIdle()
        send(vm, "next")
        assertEquals(listOf(
            LlmMessage(LlmRole.USER, "ok"), LlmMessage(LlmRole.ASSISTANT, "answer"), LlmMessage(LlmRole.USER, "next"),
        ), client.requests.last().messages.drop(1))
        client.finish(); advanceUntilIdle()
    }

    @Test fun stateCollectorsCanRestartWithoutStartingAnotherPaidRequest() = runTest {
        val vm = create(); send(vm)
        repeat(3) {
            val observer = backgroundScope.launch { vm.uiState.collect {} }
            runCurrent(); observer.cancel(); runCurrent()
        }
        assertEquals(1, client.requests.size)
        assertEquals(1, client.active)
        client.finish(); advanceUntilIdle()
    }

    @Test fun textLoopEndsGenerationKeepsPartialReplyAndMarksReasoningInterrupted() = runTest {
        val vm = create()
        send(vm)
        val fragment = "The catalog reports the following facts about model capabilities, pricing, " +
            "and published benchmark results for this test conversation. "
        client.channel.send(LlmChunk(reasoning = fragment.repeat(6)))
        advanceUntilIdle()
        val partial = reply(vm)
        assertEquals(ChatReplyStatus.FAILED, partial.status)
        assertEquals(ChatError.TEXT_LOOP, partial.error)
        assertTrue(partial.blocks.filterIsInstance<ChatContentBlock.Reasoning>().single().interrupted)
        assertFalse(vm.uiState.value.isGenerating)
        assertEquals(1, client.requests.size)
        assertEquals(0, client.active)
    }

    @Test fun errorsAreTypedAndDoNotExposeArbitraryExceptionMessages() = runTest {
        val vm = create()
        val errors = listOf(
            LlmException.Network() to ChatError.NETWORK, LlmException.Timeout() to ChatError.TIMEOUT,
            LlmException.Http(401, null) to ChatError.HTTP, LlmException.Remote() to ChatError.REMOTE,
            LlmException.ContextExceeded() to ChatError.CONTEXT_EXCEEDED,
            IllegalStateException("sensitive-secret") to ChatError.UNKNOWN,
        )
        errors.forEach { (error, expected) ->
            send(vm); client.channel.close(error); advanceUntilIdle()
            assertEquals(expected, reply(vm).error)
            assertFalse(reply(vm).toString().contains("sensitive-secret"))
            if (expected == ChatError.HTTP) assertEquals(401, reply(vm).httpStatus)
        }
    }

    @Test fun reasoningEffortSurvivesEndpointAndModelEditsAndCompatibleProtocolSwitches() = runTest {
        val vm = create()
        vm.openConfig()
        fun draft() = requireNotNull(vm.uiState.value.configDraft)
        vm.editReasoningEffort(LlmReasoningEffort.HIGH)
        val gateway = "https://gateway.example.test/custom/v1/"
        vm.editConfig(gateway, draft().apiKey, "provider/private-alias")
        assertEquals(LlmReasoningEffort.HIGH, draft().reasoningEffort)
        vm.editProtocol(LlmProtocol.OPENAI_RESPONSES)
        assertEquals(LlmReasoningEffort.HIGH, draft().reasoningEffort)
        vm.editReasoningEffort(LlmReasoningEffort.NONE)
        vm.editProtocol(LlmProtocol.ANTHROPIC_MESSAGES)
        assertEquals(LlmReasoningEffort.NONE, draft().reasoningEffort)
        vm.editProtocol(LlmProtocol.GEMINI_GENERATE_CONTENT)
        assertNull(draft().reasoningEffort)
        vm.editProtocol(LlmProtocol.ANTHROPIC_MESSAGES)
        vm.editReasoningEffort(LlmReasoningEffort.MAX)
        vm.editConfig(draft().baseUrl, draft().apiKey, "models/provider/new-alias")
        assertEquals(LlmReasoningEffort.MAX, draft().reasoningEffort)
        vm.editProtocol(LlmProtocol.GEMINI_GENERATE_CONTENT)
        assertNull(draft().reasoningEffort)
        vm.editReasoningEffort(LlmReasoningEffort.MAX)
        assertNull(draft().reasoningEffort)
        vm.editReasoningEffort(LlmReasoningEffort.XHIGH)
        vm.editProtocol(LlmProtocol.ANTHROPIC_MESSAGES)
        assertEquals(LlmReasoningEffort.XHIGH, draft().reasoningEffort)
        vm.applyConfig()
        runCurrent()
        assertEquals(gateway, configs.saved?.baseUrl)
        assertEquals("models/provider/new-alias", configs.saved?.modelId)
        assertEquals(LlmReasoningEffort.XHIGH, configs.saved?.reasoningEffort)
        val reopened = create(configured = false)
        reopened.openConfig()
        assertEquals(LlmReasoningEffort.XHIGH, reopened.uiState.value.configDraft?.reasoningEffort)
        assertEquals(LlmProtocol.ANTHROPIC_MESSAGES, reopened.uiState.value.configDraft?.protocol)
    }

    private fun TestScope.configure(vm: ChatViewModel) {
        vm.openConfig(); vm.editConfig("https://example.test/custom/root", "test-key", "model"); vm.applyConfig()
        runCurrent()
    }
    private suspend fun kotlinx.coroutines.test.TestScope.send(vm: ChatViewModel, text: String = "hello") {
        vm.setInput(text); vm.send(); runCurrent()
    }
    private fun reply(vm: ChatViewModel) = vm.uiState.value.turns.last().reply.value

    @Test fun delayedRestoreBlocksEditsAndSendingAndNeverStartsNetwork() = runTest {
        configs.saved = LlmConfig("https://example.test/api", "restored-key", "restored-model")
        configs.loadGate = CompletableDeferred()
        val vm = create(false)
        vm.setInput("hello"); vm.send(); vm.sendSuggestion("example"); vm.openConfig()
        assertTrue(vm.uiState.value.configLoading)
        assertFalse(vm.uiState.value.canSend)
        assertNull(vm.uiState.value.configDraft)
        configs.loadGate!!.complete(Unit); runCurrent()
        assertEquals("restored-model", vm.uiState.value.modelId)
        assertTrue(vm.uiState.value.canSend)
        vm.openConfig()
        assertEquals("restored-key", vm.uiState.value.configDraft!!.apiKey)
        assertTrue(vm.uiState.value.turns.isEmpty())
        assertTrue(client.requests.isEmpty())
    }

    @Test fun saveFailureKeepsOldConfigConversationAndDraftAndRetryCommitsOnce() = runTest {
        val vm = create(); send(vm); client.finish(); advanceUntilIdle()
        val turns = vm.uiState.value.turns
        configs.saveGate = CompletableDeferred()
        configs.saveError = ConfigStorageException(ConfigFailure.STORAGE)
        vm.openConfig(); vm.editConfig("https://other.test/api", "other-key", "other-model"); vm.applyConfig()
        repeat(3) { vm.applyConfig(); vm.dismissConfig(); vm.send(); vm.editConfig("bad", "bad", "bad") }
        runCurrent()
        assertTrue(vm.uiState.value.configSaving)
        assertEquals(2, configs.saves)
        assertEquals("other-model", vm.uiState.value.configDraft!!.modelId)
        assertSame(turns, vm.uiState.value.turns)
        configs.saveGate!!.complete(Unit); runCurrent()
        assertEquals("model", vm.uiState.value.modelId)
        assertEquals("model", configs.saved!!.modelId)
        assertEquals(ConfigFailure.STORAGE, vm.uiState.value.configFailure)
        assertSame(turns, vm.uiState.value.turns)
        configs.saveError = null
        vm.applyConfig(); runCurrent()
        assertEquals("other-model", vm.uiState.value.modelId)
        assertTrue(vm.uiState.value.turns.isEmpty())
        assertNull(vm.uiState.value.configDraft)
        assertEquals(1, client.requests.size)
    }

    @Test fun loadFailureIsNotAnEmptyConfigAndDoesNotAllowOverwritingUntilResetOrRetry() = runTest {
        configs.loadError = ConfigStorageException(ConfigFailure.KEY_UNAVAILABLE)
        val vm = create(false)
        vm.setInput("hello"); vm.openConfig(); vm.editConfig("https://test.test", "key", "model"); vm.applyConfig(); vm.send()
        assertTrue(vm.uiState.value.configLoadFailed)
        assertEquals(ConfigFailure.KEY_UNAVAILABLE, vm.uiState.value.configFailure)
        assertEquals(0, configs.saves)
        configs.loadError = null
        configs.saved = LlmConfig("https://example.test", "key", "recovered")
        vm.retryLoadConfig(); runCurrent()
        assertFalse(vm.uiState.value.configLoadFailed)
        assertEquals("recovered", vm.uiState.value.configDraft!!.modelId)
        assertTrue(client.requests.isEmpty())
    }

    @Test fun readableConfigurationCannotBeCleared() = runTest {
        val vm = create()
        vm.openConfig(); vm.requestClearConfig(); vm.clearConfig(); runCurrent()
        assertFalse(vm.uiState.value.confirmClearConfig)
        assertEquals(0, configs.clears)
        assertNotNull(configs.saved)
    }

    @Test fun unreadableConfigRequiresConfirmationAndOpensFreshDraftWithoutNetwork() = runTest {
        configs.saved = LlmConfig("https://example.test", "old-key", "unreadable")
        configs.loadError = ConfigStorageException(ConfigFailure.KEY_UNAVAILABLE)
        var prefillReads = 0
        val vm = create(configured = false, prefill = LlmConfigPrefill {
            prefillReads++
            LlmConfig("https://prefill.example.test/v1/", "prefill-key", "prefill-model")
        })
        vm.setInput("draft")
        vm.clearConfig(); runCurrent()
        assertNotNull(configs.saved)
        vm.openConfig(); vm.requestClearConfig(); vm.cancelClearConfig(); vm.clearConfig(); runCurrent()
        assertNotNull(configs.saved)
        vm.requestClearConfig(); vm.clearConfig(); vm.clearConfig(); runCurrent()
        assertNull(configs.saved)
        assertEquals(1, configs.clears)
        assertNull(vm.uiState.value.modelId)
        assertTrue(vm.uiState.value.turns.isEmpty())
        assertEquals("", vm.uiState.value.input)
        assertNotNull(vm.uiState.value.configDraft)
        assertFalse(vm.uiState.value.configLoadFailed)
        assertEquals("", vm.uiState.value.configDraft!!.apiKey)
        assertEquals(0, prefillReads)
        configs.loadError = null
        assertNull(create(false).uiState.value.modelId)
        assertTrue(client.requests.isEmpty())
    }

    @Test fun failedClearDisablesOldCredentialsAndCanBeRetriedWithoutLeakingError() = runTest {
        configs.saved = LlmConfig("https://example.test", "old-key", "unreadable")
        configs.loadError = ConfigStorageException(ConfigFailure.KEY_UNAVAILABLE)
        val vm = create(false)
        configs.clearError = IllegalStateException("sensitive-secret")
        vm.openConfig(); vm.requestClearConfig(); vm.clearConfig(); runCurrent()
        assertNull(vm.uiState.value.modelId)
        assertTrue(vm.uiState.value.configLoadFailed)
        assertEquals(ConfigFailure.STORAGE, vm.uiState.value.configFailure)
        assertFalse(vm.uiState.value.toString().contains("sensitive-secret"))
        configs.clearError = null
        vm.requestClearConfig(); vm.clearConfig(); runCurrent()
        assertFalse(vm.uiState.value.configLoadFailed)
        assertNull(configs.saved)
    }

    private class MemoryHistory : ChatHistoryRepository {
        val sessions = mutableMapOf<String, ChatSession>()
        private val items = MutableStateFlow<List<ChatSessionSummary>>(emptyList())
        private var selected: String? = null
        var insertGate: CompletableDeferred<Unit>? = null
        var failInsert = false
        var checkpoints = 0

        override fun observeSessions() = items
        override suspend fun restore() = sessions[selected]
        override suspend fun select(id: String?): ChatSession? {
            selected = id
            return restore()
        }

        override suspend fun create(session: ChatSessionSummary, turn: ChatHistoryTurn, input: String, scroll: ChatScrollPosition) {
            insertGate?.await()
            check(!failInsert)
            sessions[session.id] = ChatSession(session.id, input, scroll, listOf(turn))
            items.value += session
            selected = session.id
        }

        override suspend fun appendTurn(
            sessionId: String, turn: ChatHistoryTurn, input: String, scroll: ChatScrollPosition, updatedAtEpochMillis: Long,
        ) {
            val current = sessions.getValue(sessionId)
            sessions[sessionId] = current.copy(input = input, scroll = scroll, turns = current.turns + turn)
            update(sessionId) { it.copy(updatedAtEpochMillis = updatedAtEpochMillis) }
        }

        override suspend fun checkpointTurn(sessionId: String, turn: ChatHistoryTurn, updatedAtEpochMillis: Long) {
            checkpoints++
            val current = sessions.getValue(sessionId)
            sessions[sessionId] = current.copy(turns = current.turns.map { if (it.id == turn.id) turn else it })
            update(sessionId) { it.copy(updatedAtEpochMillis = updatedAtEpochMillis) }
        }

        override suspend fun saveView(sessionId: String, input: String, scroll: ChatScrollPosition) {
            sessions[sessionId] = sessions.getValue(sessionId).copy(input = input, scroll = scroll)
        }

        override suspend fun rename(sessionId: String, title: String) = update(sessionId) { it.copy(title = title) }
        override suspend fun setPinned(sessionId: String, pinned: Boolean) = update(sessionId) { it.copy(pinned = pinned) }
        override suspend fun delete(sessionId: String) {
            sessions.remove(sessionId)
            items.value = items.value.filterNot { it.id == sessionId }
            if (selected == sessionId) selected = null
        }

        private fun update(id: String, transform: (ChatSessionSummary) -> ChatSessionSummary) {
            items.value = items.value.map { if (it.id == id) transform(it) else it }
        }
    }

    private class FakeConfigs : LlmConfigRepository {
        var saved: LlmConfig? = null
        var loadGate: CompletableDeferred<Unit>? = null
        var saveGate: CompletableDeferred<Unit>? = null
        var loadError: Exception? = null
        var saveError: Exception? = null
        var clearError: Exception? = null
        var saves = 0
        var clears = 0
        override suspend fun load(): LlmConfig? {
            loadGate?.await(); loadError?.let { throw it }; return saved
        }
        override suspend fun save(config: LlmConfig) {
            saves++; saveGate?.await(); saveError?.let { throw it }; saved = config
        }
        override suspend fun clear() { clears++; clearError?.let { throw it }; saved = null }
    }

    private class FakeClient : LlmClient {
        val requests = mutableListOf<LlmRequest>()
        lateinit var channel: Channel<LlmChunk>
        var active = 0
        var released = 0
        override suspend fun complete(config: LlmConfig, request: LlmRequest): LlmResponse = error("stream only")
        override fun stream(config: LlmConfig, request: LlmRequest) = flow {
            requests += request
            val input = Channel<LlmChunk>(Channel.UNLIMITED).also { channel = it }
            active++
            try { for (chunk in input) emit(chunk) } finally { active--; released++; input.cancel() }
        }
        suspend fun delta(text: String) { channel.send(LlmChunk(text)) }
        suspend fun call(call: LlmToolCall) {
            channel.send(LlmChunk(finishReason = "tool_calls", toolCalls = listOf(call)))
            finish()
        }
        fun finish() { channel.close() }
    }
}
