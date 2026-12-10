package io.github.chenlongapps.modelatlas.ui.chat

import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.WindowManager
import android.content.ClipboardManager
import android.content.ClipDescription
import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import io.github.chenlongapps.modelatlas.MainActivity
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import io.github.chenlongapps.modelatlas.ai.ChatToolActivity
import io.github.chenlongapps.modelatlas.ai.ChatToolStatus
import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatOrchestrator
import io.github.chenlongapps.modelatlas.ai.tools.LlmTool
import io.github.chenlongapps.modelatlas.ai.tools.ToolParameter
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import io.github.chenlongapps.modelatlas.ai.tools.ToolExecutor
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolInvocation
import io.github.chenlongapps.modelatlas.ai.tools.ToolRegistry
import io.github.chenlongapps.modelatlas.ai.tools.ToolSession
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmReasoningEffort
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigRepository
import io.github.chenlongapps.modelatlas.ai.config.ConfigStorageException
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigPrefill
import io.github.chenlongapps.modelatlas.ai.config.ConfigFailure
import io.github.chenlongapps.modelatlas.testing.saveRegressionScreenshot
import io.github.chenlongapps.modelatlas.ui.ModelAtlasScaffold
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import java.time.Clock
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flow
import org.junit.After
import org.junit.Assert.*
import kotlin.time.TestTimeSource
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ChatScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val store = ViewModelStore()
    private val fake = FakeClient()
    private val configs = MemoryConfigs()
    private lateinit var vm: ChatViewModel
    private lateinit var view: View
    private lateinit var lifecycle: LifecycleRegistry
    private var exits = 0

    @Before fun matchProductionWindowPolicy() {
        compose.activityRule.scenario.onActivity { activity ->
            // 通用测试宿主默认可能平移整窗；与 MainActivity 一样让 Compose 处理 IME insets。
            val mainActivity = activity.packageManager.getActivityInfo(ComponentName(activity, MainActivity::class.java), 0)
            activity.window.setSoftInputMode(mainActivity.softInputMode)
            activity.enableEdgeToEdge()
            activity.window.isNavigationBarContrastEnforced = false
        }
    }

    @After fun close() { InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() } }

    @Test fun missingConfigDisablesSuggestionsAndSavingDoesNotSend() {
        show(configured = false)
        val setup = compose.onNodeWithTag("chat-config-setup").assertIsDisplayed()
        setup.assert(hasText("配置会话"))
        compose.onNodeWithText("消息将发送至你配置的 API。", substring = true).assertDoesNotExist()
        val suggestions = compose.onAllNodesWithTag("chat-suggestion")
        suggestions.assertCountEquals(3).assertAll(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
        compose.onNodeWithTag("chat-exit").assertIsEnabled()
        compose.runOnIdle { vm.setInput("尚未配置") }
        compose.onNodeWithTag("chat-send").assertIsNotEnabled()
        saveRegressionScreenshot("chat-first-setup")
        setup.performClick()
        compose.onNodeWithTag("chat-config-sheet").assertIsDisplayed()
        compose.onNodeWithContentDescription("关闭").performClick()
        compose.runOnIdle { configure(); vm.setInput(" \n ") }
        setup.assertDoesNotExist()
        compose.onNodeWithTag("chat-exit").assertIsEnabled()
        assertEquals(0, fake.calls.get())
    }

    @Test fun loadingShowsProgressWithoutPrematureSetupAction() {
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) { ChatScreen(ChatUiState(configLoading = true)) }
        }
        compose.onNodeWithText("正在读取配置…").assertIsDisplayed().assert(politeStatus)
        compose.onNodeWithTag("chat-config-setup").assertDoesNotExist()
        compose.onAllNodesWithTag("chat-suggestion").assertCountEquals(3)
            .assertAll(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
        compose.onNodeWithTag("chat-history").performClick()
        compose.onNodeWithTag("chat-config").assertIsNotEnabled()
    }

    @Test fun suggestionsStayStableAndTapSendsOnlyThatQuestionWithoutChangingDraft() {
        show(tools = setOf(fakeCatalogTool()))
        val suggestions = compose.onAllNodesWithTag("chat-suggestion")
        fun questions() = suggestions.fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].single().text }

        val catalogQuestions = listOf(
            R.string.chat_suggestion_catalog_search,
            R.string.chat_suggestion_catalog_detail,
            R.string.chat_suggestion_catalog_ranking,
            R.string.chat_suggestion_catalog_prices,
        ).map { compose.activity.getString(it) }
        val shown = questions()
        assertEquals(3, shown.size)
        assertEquals(3, shown.toSet().size)
        assertTrue(catalogQuestions.containsAll(shown))
        openChatConfig()
        compose.onNodeWithContentDescription("关闭").performClick()
        compose.runOnIdle { vm.setInput("手写草稿") }
        assertEquals(shown, questions())
        suggestions[0].performClick()
        compose.waitUntil { fake.calls.get() == 1 }
        compose.onNode(hasText(shown.first()) and hasAnyAncestor(hasTestTag("chat-user-1"))).assertIsDisplayed()
        compose.onNodeWithTag("chat-input").assert(hasText("手写草稿"))
        suggestions.assertCountEquals(0)
        assertEquals(listOf(LlmRole.SYSTEM, LlmRole.USER), fake.lastRequest.messages.map { it.role })
        assertEquals(LlmMessage(LlmRole.USER, shown.first()), fake.lastRequest.messages.last())
        assertEquals(listOf("search_models"), fake.lastRequest.tools.map { it.name })
    }

    @Test fun disablingCatalogToolsShowsPlainSuggestionsWithoutSending() {
        show(tools = setOf(fakeCatalogTool()))
        openChatConfig()
        compose.onNodeWithTag("chat-catalog-tools").performClick()
        compose.onNodeWithTag("chat-config-apply").performClick()

        val plainQuestions = listOf(
            R.string.chat_suggestion_context,
            R.string.chat_suggestion_price,
            R.string.chat_suggestion_weights,
        ).map { compose.activity.getString(it) }
        val suggestions = compose.onAllNodesWithTag("chat-suggestion")
        assertEquals(plainQuestions, suggestions.fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].single().text })
        assertEquals(0, fake.calls.get())

        suggestions[0].performClick()
        compose.waitUntil { fake.calls.get() == 1 }
        assertEquals(LlmMessage(LlmRole.USER, plainQuestions.first()), fake.lastRequest.messages.last())
        assertTrue(fake.lastRequest.tools.isEmpty())
    }

    @Test fun newChatConfirmsBeforeClearingConversationAndDraft() {
        show()
        val newChat = compose.onNodeWithTag("chat-new").assertContentDescriptionEquals(compose.activity.getString(R.string.chat_new))
        newChat.assertIsNotEnabled()
        send()
        fake.channel.trySend(LlmChunk("正在生成的回答"))
        awaitReply(1, "正在生成的回答").assertIsDisplayed()
        compose.runOnIdle { vm.setInput("未发送的草稿") }

        newChat.assertIsEnabled().performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.chat_config_cancel)).performClick()
        compose.onNodeWithTag("chat-turn-1").assertIsDisplayed()
        compose.onNodeWithTag("chat-input").assert(hasText("未发送的草稿"))
        assertEquals(1, fake.active.get())

        newChat.performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.chat_new_confirm)).performClick()
        compose.waitUntil { fake.active.get() == 0 }
        newChat.assertIsNotEnabled()
        compose.onNodeWithTag("chat-turn-1").assertDoesNotExist()
        compose.onAllNodesWithTag("chat-suggestion").assertCountEquals(3)
        compose.onNodeWithTag("chat-exit").assertIsEnabled()
        openChatConfig()
        compose.onNodeWithTag("chat-config-sheet").assertIsDisplayed()
        assertEquals(1, fake.calls.get())
    }

    @Test fun streamingAppendsOneMessageAndStopRetainsItThenRetryDoesNotDuplicateUser() {
        show()
        val back = compose.onNodeWithTag("chat-exit").assertIsEnabled()
        val send = compose.onNodeWithTag("chat-send")
        val stop = compose.onNodeWithTag("chat-stop")
        compose.onNodeWithTag("chat-input").performClick()
        compose.waitUntil(5_000) { imeVisible() }
        compose.onNodeWithTag("chat-input").performTextInput("问题\n第二行")
        send.assertIsEnabled().performClick()
        compose.waitUntil { fake.calls.get() == 1 }
        val waiting = compose.onNodeWithText("正在等待回复…")
        compose.waitUntil(5_000) { waiting.isDisplayed() }
        waiting.assert(politeStatus)
        stop.assertIsEnabled().assertContentDescriptionEquals("停止")
        send.assertDoesNotExist()
        back.assertDoesNotExist()
        compose.onNodeWithTag("chat-back").assertIsDisplayed()
        fake.channel.trySend(LlmChunk("第一段\n"))
        fake.channel.trySend(LlmChunk("第二段"))
        awaitReply(1, "第一段\n第二段").assertIsDisplayed()
        compose.onNodeWithTag("chat-reply-1").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        compose.onAllNodesWithTag("chat-turn-1").assertCountEquals(1)
        stop.assertIsEnabled().performClick()
        compose.waitUntil { fake.active.get() == 0 }
        compose.onNodeWithText("已停止生成。").assertIsDisplayed().assert(politeStatus)
        stop.assertDoesNotExist()
        back.assertIsEnabled().assertContentDescriptionEquals("退出助手")
        awaitReply(1, "第一段\n第二段").assertIsDisplayed()
        compose.onNodeWithTag("chat-retry").performClick()
        compose.waitUntil { fake.calls.get() == 2 }
        compose.runOnIdle { assertEquals(1, vm.uiState.value.turns.size) }
        fake.channel.trySend(LlmChunk("完整回答")); fake.channel.close()
        awaitReply(1, "完整回答").assertIsDisplayed()
        compose.onNodeWithText("第一段\n第二段").assertDoesNotExist()
    }

    @Test fun failureKeepsPartialTextAndDisplaysExplicitRetry() {
        show(); send()
        fake.channel.trySend(LlmChunk("部分文本"))
        fake.channel.close(LlmException.Protocol())
        val partial = awaitReply(1, "部分文本")
        compose.waitUntil(5_000) { partial.isDisplayed() }
        compose.onNodeWithText("响应格式错误或传输中断，回复未完成。").assertIsDisplayed().assert(politeStatus)
        compose.onNodeWithTag("chat-retry").assertIsDisplayed()
        assertEquals(1, fake.calls.get())
    }

    @Test fun contextExceededKeepsPartialReplyAndPointsToNewChat() {
        show(); send()
        fake.channel.trySend(LlmChunk("部分文本"))
        fake.channel.close(LlmException.ContextExceeded())
        awaitReply(1, "部分文本").assertIsDisplayed()
        compose.onNodeWithText("对话超出模型的上下文上限。请开启新聊天继续。")
            .assertIsDisplayed().assert(politeStatus)
        compose.onNodeWithTag("chat-new").assertIsDisplayed().performClick()
        assertEquals(1, fake.calls.get())
        compose.runOnIdle { assertTrue(vm.uiState.value.turns.isEmpty()) }
    }

    @Test fun repeatedTextStopsAndAnnouncesTheReasonWithPartialReply() {
        show(); send()
        val fragment = "The catalog reports the following facts about model capabilities, pricing, " +
            "and published benchmark results for this test conversation. "
        fake.channel.trySend(LlmChunk(fragment.repeat(6)))
        compose.waitUntil(5_000) { fake.active.get() == 0 }
        awaitReply(1, fragment.trimEnd(), substring = true)
        compose.onNodeWithTag("chat-messages").performScrollToNode(hasText("检测到模型反复生成相同内容，已停止生成。"))
        compose.onNodeWithText("检测到模型反复生成相同内容，已停止生成。")
            .assertIsDisplayed().assert(politeStatus)
        assertEquals(1, fake.calls.get())
    }

    @Test fun toolsShowActualStatesInOrderAndExpansionHidesFreeText() {
        show(tools = setOf(fakeCatalogTool()))
        compose.runOnIdle {
            vm.setInput("查询本地模型")
            vm.send()
        }
        compose.waitUntil(5_000) { fake.calls.get() == 1 }
        fake.channel.trySend(LlmChunk(finishReason = "tool_calls", toolCalls = listOf(
            LlmToolCall("a", "search_models", """{"query":"private-search-value"}"""),
            LlmToolCall("b", "private-tool-name", "{}"),
            LlmToolCall("c", "search_models", """{"query":"wait"}"""),
        )))
        fake.channel.close()

        val process = compose.onNodeWithTag("chat-process-1-0")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("正在搜索本地模型…")).fetchSemanticsNodes().isNotEmpty() }
        process.assert(hasText("正在搜索本地模型…")).assert(politeStatus)
        compose.onNodeWithTag("chat-tool-group-1-0").assertDoesNotExist()
        process.performClick()
        compose.onNodeWithTag("chat-tool-group-1-2").performClick()
        val running = compose.onNodeWithTag("chat-tool-1-2")
        running.assert(hasText("搜索本地模型 · 查询中")).assert(politeStatus)
        compose.onNodeWithTag("chat-stop").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { !vm.uiState.value.isGenerating }
        running.assert(hasText("搜索本地模型 · 已取消"))
        process.assert(hasText("执行已中断 · 3 次工具调用"))
        compose.onNodeWithTag("chat-tool-group-1-0").performClick()
        compose.onNodeWithTag("chat-tool-1-0")
            .assert(hasText("搜索本地模型 · 返回 2 个结果"))
            .assert(hasText("已返回部分匹配结果。"))
        compose.onNodeWithTag("chat-tool-group-1-1").performClick()
        compose.onNodeWithTag("chat-tool-1-1").assert(hasText("目录工具 · 查询失败"))
        compose.onNodeWithText("private-", substring = true).assertDoesNotExist()
        process.performClick()
        compose.onNodeWithTag("chat-tool-1-2").assertDoesNotExist()
        assertEquals(1, fake.calls.get())
    }

    @Test fun recommendationToolsShowActualParametersAndResultPreview() {
        val calls = listOf(
            LlmToolCall("rank", "get_benchmark_ranking", """{"benchmark":"SWE-bench"}"""),
            LlmToolCall("scores", "get_model_benchmarks", """{"id":"lab/model"}"""),
            LlmToolCall("prices", "get_model_prices", """{"provider_id":"provider"}"""),
        )
        val tools = calls.zip(listOf("benchmark", "id", "provider_id")).map { (call, field) ->
            object : LlmTool {
                override val name = call.name
                override val description = call.name
                override val parameters = mapOf(field to ToolParameter.text("Query", 120, showValue = true))
                override suspend fun execute(arguments: JsonObject, session: ToolSession): ToolResult =
                    ToolResult.Success(Json.parseToJsonElement("""{"rankings":[{"model_name":"Model A"}]}"""), 1)
            }
        }.toSet()
        show(tools = tools)
        compose.runOnIdle {
            vm.setInput("查询评测和价格")
            vm.send()
        }
        compose.waitUntil { fake.calls.get() == 1 }
        fake.channel.trySend(LlmChunk(finishReason = "tool_calls", toolCalls = calls))
        fake.channel.close()
        compose.waitUntil { fake.calls.get() == 2 }
        fake.channel.trySend(LlmChunk("查询结果")); fake.channel.close()

        val process = compose.onNodeWithTag("chat-process-1-0").assert(hasText("已执行 3 次工具调用"))
        process.performClick()
        val names = listOf("查询评测榜单", "查询评测成绩", "查询服务商价格")
        val arguments = listOf("评测 · SWE-bench", "规范模型 ID · lab/model", "服务商 ID · provider")
        for ((index, name) in names.withIndex()) {
            val node = compose.onNodeWithTag("chat-tool-group-1-$index").assert(hasText("$name · 1 次调用"))
            node.performClick()
            val record = compose.onNodeWithTag("chat-tool-1-$index")
            record.assert(hasText("$name · 返回 1 个结果")).assert(hasText(arguments[index]))
            if (index == 0) record.assert(hasText("结果包括 Model A"))
            node.performClick()
        }
    }

    @Test fun toolGroupsStayInlineAroundReasoningAnswerAndNativeComponents() {
        val search = ChatToolActivity("search", ToolInvocation("search_models"), ChatToolStatus.SUCCEEDED, count = 3)
        val detail = ChatToolActivity(
            "detail", ToolInvocation("get_model_detail"), ChatToolStatus.FAILED, error = ToolError.NOT_FOUND,
        )
        val show = ChatToolActivity("display", ToolInvocation("show_data"), ChatToolStatus.SUCCEEDED, count = 1, visible = false)
        val blocks = listOf(
            ChatContentBlock.Reasoning("检查已完成", durationMillis = 1600),
            search,
            search.copy(callId = "search-again"),
            ChatContentBlock.Reasoning("比较摘要", durationMillis = 500),
            ChatContentBlock.Markdown("来自本地目录的结果"),
            detail,
            show,
            ChatContentBlock.Data(AssistantDataComponent.ModelList(listOf(ModelSummary("lab/model", "原生模型")))),
            search.copy(callId = "search-later"),
        )
        val turn = ChatTurn(1, "查找模型").apply { update(ChatReply(blocks, ChatReplyStatus.COMPLETE)) }
        compose.setContent { ModelAtlasTheme(dynamicColor = false) { ChatScreen(ChatUiState(turns = listOf(turn))) } }
        val first = compose.onNodeWithTag("chat-process-1-0").assert(hasText("已思考 2 秒 · 2 次工具调用"))
        val body = awaitReply(1, "来自本地目录的结果")
        val failed = compose.onNodeWithTag("chat-process-1-5").assert(hasText("执行遇到错误 · 2 次工具调用"))
        val card = compose.onNodeWithText("原生模型")
        val later = compose.onNodeWithTag("chat-process-1-8").assert(hasText("已执行 1 次工具调用"))
        val positions = listOf(first, body, failed, card, later).map { it.fetchSemanticsNode().positionInRoot.y }
        assertTrue(positions.zipWithNext().all { (before, after) -> before < after })
        compose.onNodeWithTag("chat-reasoning-1-0").assertDoesNotExist()
        compose.onNodeWithTag("chat-tool-group-1-1").assertDoesNotExist()
        saveRegressionScreenshot("chat-inline-activity")

        first.performClick()
        val steps = listOf(
            compose.onNodeWithTag("chat-reasoning-1-0").assert(hasText("思考 · 1 秒")),
            compose.onNodeWithTag("chat-tool-group-1-1").assert(hasText("搜索本地模型 · 2 次调用")),
            compose.onNodeWithTag("chat-reasoning-1-3").assert(hasText("思考 · 不到 1 秒")),
        )
        assertTrue(steps.map { it.fetchSemanticsNode().positionInRoot.y }.zipWithNext().all { (before, after) -> before < after })
        compose.onNodeWithTag("chat-tool-group-1-2").assertDoesNotExist()
        steps.first().performClick()
        awaitReply(1, "检查已完成")
        steps[1].performClick()
        compose.onNodeWithTag("chat-tool-1-1").assert(hasText("搜索本地模型 · 返回 3 个结果"))
        compose.mainClock.advanceTimeBy(500)
        saveRegressionScreenshot("chat-execution-timeline")
        first.performClick()
        failed.performClick()
        compose.onNodeWithTag("chat-tool-group-1-6").assert(hasText("展示原生数据 · 1 次调用"))
        compose.onNodeWithTag("chat-tool-group-1-5").performClick()
        compose.onNodeWithTag("chat-tool-1-5").assert(hasText("本地目录中没有此模型。"))
    }

    @Test fun executionExpansionSurvivesStreamingParallelToolsAndCompletion() {
        val timeSource = TestTimeSource()
        val first = ChatContentBlock.Reasoning("第一段思考", startedAt = timeSource.markNow())
        val turn = ChatTurn(1, "问题").apply { update(ChatReply(listOf(first), ChatReplyStatus.STREAMING)) }
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            ModelAtlasTheme(darkTheme = true, dynamicColor = false) { ChatScreen(ChatUiState(turns = listOf(turn))) }
        }
        fun publish(vararg blocks: ChatContentBlock) {
            compose.runOnIdle { turn.update(ChatReply(blocks.toList(), ChatReplyStatus.STREAMING)) }
        }
        val header = compose.onNodeWithTag("chat-process-1-0").assert(hasText("正在思考…"))
        val reasoning = compose.onNodeWithTag("chat-reasoning-1-0")
        reasoning.assertDoesNotExist()
        header.performClick()
        reasoning.performClick()
        publish(first.copy(text = "更新后的思考"))
        awaitReply(1, "更新后的思考")

        val completed = ChatContentBlock.Reasoning("更新后的思考", durationMillis = 2000)
        val search = ChatToolActivity("search", ToolInvocation("search_models"))
        val lookup = ChatToolActivity("detail", ToolInvocation("get_model_detail"))
        publish(completed, search)
        header.assert(hasText("正在搜索本地模型…"))
        publish(completed, search, lookup)
        header.assert(hasText("正在查询模型详情…"))
        val lookedUp = lookup.copy(status = ChatToolStatus.SUCCEEDED)
        publish(completed, search, lookedUp)
        header.assert(hasText("正在搜索本地模型…"))
        val searched = search.copy(status = ChatToolStatus.SUCCEEDED)
        publish(completed, searched, lookedUp)
        header.assert(hasText("正在等待模型回复…"))
        val next = ChatContentBlock.Reasoning("下一段思考", startedAt = timeSource.markNow())
        publish(completed, searched, lookedUp, next)
        header.assert(hasText("正在分析查询结果…"))
        restoration.emulateSavedInstanceStateRestore()
        awaitReply(1, completed.text)
        header.performClick()
        val finalBlocks = listOf(
            completed, searched, lookedUp, next.copy(startedAt = null, durationMillis = 400),
            ChatContentBlock.Markdown("正文"),
        )
        compose.runOnIdle { turn.update(ChatReply(finalBlocks, ChatReplyStatus.COMPLETE)) }
        header.assert(hasText("已思考 2 秒 · 2 次工具调用"))
        reasoning.assertDoesNotExist()
        header.performClick()
        awaitReply(1, completed.text)
        compose.onNodeWithText(next.text).assertDoesNotExist()
        compose.onNodeWithTag("chat-reasoning-1-3").performClick()
        awaitReply(1, next.text)
    }

    @Test fun toolRejectionOffersPlainModeWithoutAutomaticallySendingAnotherRequest() {
        show(tools = setOf(fakeCatalogTool()))
        send()
        fake.channel.close(LlmException.ToolsUnsupported())
        compose.onNodeWithTag("chat-use-plain").assertIsEnabled().performClick()
        assertEquals(1, fake.calls.get())
        compose.onNodeWithText("已切换到普通聊天。").assertIsDisplayed()
        compose.onNodeWithTag("chat-retry").performClick()
        compose.waitUntil { fake.calls.get() == 2 }
        assertTrue(fake.lastRequest.tools.isEmpty())
        assertEquals(listOf(LlmRole.SYSTEM, LlmRole.USER), fake.lastRequest.messages.map { it.role })
        fake.channel.close()
    }

    private fun fakeCatalogTool(): LlmTool = object : LlmTool {
        override val name = "search_models"
        override val description = "Local model search"
        override val parameters = mapOf("query" to ToolParameter.text("Search text", 64))
        override suspend fun execute(arguments: JsonObject, session: ToolSession): ToolResult {
            if (arguments["query"]?.jsonPrimitive?.content == "wait") awaitCancellation()
            return ToolResult.Success(JsonPrimitive("private-result-data"), count = 2, truncated = true)
        }
    }

    @Test fun configurationSheetValidatesAndAppliesWithoutNetwork() {
        show(configured = false)
        openChatConfig()
        compose.onNodeWithTag("chat-config-apply").performClick()
        for (field in listOf("chat-base-url", "chat-api-key", "chat-model-id")) {
            compose.onNodeWithTag(field).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        }
        val urlError = compose.onNodeWithText("请输入有效的 HTTPS API 根路径", substring = true)
        urlError.performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("chat-base-url").performTextInput("https://example.test/custom/api")
        urlError.assertDoesNotExist()
        compose.onNodeWithTag("chat-api-key").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        compose.onNodeWithTag("chat-api-key").performTextInput("test-key")
        compose.onNodeWithTag("chat-model-id").performTextInput("test-model")
        compose.onNodeWithTag("chat-config-apply").performClick()
        compose.onNodeWithTag("chat-config-sheet").assertDoesNotExist()
        compose.onNodeWithTag("chat-config-setup").assertDoesNotExist()
        compose.runOnIdle { assertEquals("test-model", configs.config?.modelId) }
        assertEquals(0, fake.calls.get())
    }

    @Test fun configurationHelpAndKeyVisibilityAreOnDemandInASecureWindow() {
        show()
        openChatConfig()
        compose.onNodeWithText("配置仅保存在本机", substring = true).assertDoesNotExist()
        compose.onNodeWithText("连接助手使用的模型服务。").assertDoesNotExist()
        compose.onNodeWithText("清除已保存配置").assertDoesNotExist()
        compose.onNodeWithText("重新配置").assertDoesNotExist()
        val sheet = sheetView()
        compose.runOnIdle {
            val window = (sheet.parent as DialogWindowProvider).window
            assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
        val formOrder = listOf(
            "chat-protocol", "chat-base-url", "chat-api-key", "chat-model-id",
            "chat-reasoning-effort", "chat-catalog-tools", "chat-config-apply",
        ).map { compose.onNodeWithTag(it).fetchSemanticsNode() }
        assertTrue(formOrder.zipWithNext().all { (above, below) ->
            above.positionInRoot.y + above.size.height <= below.positionInRoot.y
        })
        val hint = compose.onNodeWithText("填写完整的 HTTPS API 根路径", substring = true)
        hint.assertDoesNotExist()
        compose.onNodeWithContentDescription("显示 API Base URL 填写说明").performClick()
        hint.performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("隐藏 API Base URL 填写说明").performClick()
        hint.assertDoesNotExist()

        val key = compose.onNodeWithTag("chat-api-key")
        val masked = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)
        val obfuscated = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("•".repeat(8)))
        key.assert(masked and obfuscated)
        compose.onNodeWithContentDescription("显示 API Key").performClick()
        key.assert(masked and SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("test-key")))
        compose.onNodeWithContentDescription("隐藏 API Key").performClick()
        key.assert(masked and obfuscated)
        compose.onNodeWithContentDescription("显示 API Key").performClick()
        compose.onNodeWithContentDescription("关闭").performClick()
        openChatConfig()
        key.assert(masked and obfuscated)
    }

    @Test fun responsesSettingsAreOptInAndPersistOnlyWhenApplied() {
        show()
        openChatConfig()
        LlmProtocol.entries.forEach { protocol ->
            compose.onNodeWithTag("chat-protocol-${protocol.name}").performScrollTo().assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        }
        val completions = compose.onNodeWithTag("chat-protocol-CHAT_COMPLETIONS").assertIsSelected()
        compose.onNodeWithTag("chat-protocol-OPENAI_RESPONSES")
            .performScrollTo().performClick().assertIsSelected()
        completions.assertIsNotSelected()
        compose.onNodeWithTag("chat-effort-DEFAULT").assertIsSelected()
        compose.onNodeWithTag("chat-effort-HIGH").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("chat-effort-DEFAULT").assertIsNotSelected()
        compose.runOnIdle { assertEquals(LlmProtocol.CHAT_COMPLETIONS, configs.config?.protocol) }
        compose.onNodeWithTag("chat-config-apply").performClick()
        compose.runOnIdle {
            assertEquals(LlmProtocol.OPENAI_RESPONSES, configs.config?.protocol)
            assertEquals(LlmReasoningEffort.HIGH, configs.config?.reasoningEffort)
            assertEquals("test-key", configs.config?.apiKey)
        }
        openChatConfig()
        compose.onNodeWithTag("chat-effort-HIGH").assertIsSelected()
        assertEquals(0, fake.calls.get())
    }

    @Test fun anthropicConfigurationOffersEveryEffort() {
        show()
        openChatConfig()
        compose.onNodeWithTag("chat-protocol-ANTHROPIC_MESSAGES").performScrollTo().performClick()
        compose.onNodeWithTag("chat-thinking-budget").assertDoesNotExist()
        compose.onNodeWithTag("chat-model-id").performScrollTo().performTextReplacement("provider/private-alias")
        compose.onNodeWithTag("chat-thinking-mode").assertDoesNotExist()
        LlmReasoningEffort.entries.forEach { effort ->
            compose.onNodeWithTag("chat-effort-${effort.name}").assertIsEnabled()
        }
        compose.onNodeWithTag("chat-effort-NONE").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("chat-config-apply").performClick()
        compose.runOnIdle {
            assertEquals(LlmProtocol.ANTHROPIC_MESSAGES, configs.config?.protocol)
            assertEquals(LlmReasoningEffort.NONE, configs.config?.reasoningEffort)
        }
        assertEquals(0, fake.calls.get())
    }

    @Test fun geminiHidesUnsupportedEffortsAndKeepsCompatibleSelection() {
        show()
        openChatConfig()
        compose.onNodeWithTag("chat-effort-MAX").performScrollTo().performClick().assertIsSelected()
        val gemini = compose.onNodeWithTag("chat-protocol-GEMINI_GENERATE_CONTENT")
        gemini.performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("chat-effort-DEFAULT").assertIsSelected()
        compose.onNodeWithTag("chat-effort-NONE").assertDoesNotExist()
        compose.onNodeWithTag("chat-effort-MAX").assertDoesNotExist()
        val high = compose.onNodeWithTag("chat-effort-HIGH")
        high.performScrollTo().performClick().assertIsSelected()
        val model = compose.onNodeWithTag("chat-model-id")
        model.performScrollTo().performTextReplacement("models/provider/new-alias")
        high.assertIsSelected()
        compose.onNodeWithTag("chat-protocol-OPENAI_RESPONSES").performScrollTo().performClick()
        compose.onNodeWithTag("chat-effort-MAX").assertIsEnabled()
        gemini.performScrollTo().performClick()
        high.assertIsSelected()
        compose.onNodeWithTag("chat-thinking-budget").assertDoesNotExist()
        compose.onNodeWithTag("chat-config-apply").performClick()
        compose.runOnIdle {
            assertEquals(LlmProtocol.GEMINI_GENERATE_CONTENT, configs.config?.protocol)
            assertEquals(LlmReasoningEffort.HIGH, configs.config?.reasoningEffort)
        }
        assertEquals(0, fake.calls.get())
    }

    @Test fun thinkingRejectionPromptsForConfigurationWithoutResending() {
        show()
        send()
        fake.channel.close(LlmException.ThinkingRejected())
        val notice = compose.onNodeWithText("模型服务拒绝了思考参数。请在会话配置中调整思考设置。")
        compose.waitUntil(5_000) { notice.isDisplayed() }
        notice.assert(politeStatus)
        assertEquals(1, fake.calls.get())
    }

    @Test fun prefilledConfigurationMasksTheKeyAndWaitsForApply() {
        val prefill = LlmConfig("https://prefill.example.test/v1/", "test-key", "prefill-model")
        show(configured = false, prefill = LlmConfigPrefill { prefill })
        openChatConfig()
        compose.onNodeWithTag("chat-base-url").assert(hasText(prefill.baseUrl))
        compose.onNodeWithTag("chat-model-id").assert(hasText(prefill.modelId))
        compose.onNodeWithTag("chat-api-key").assert(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Password) and
                SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("•".repeat(prefill.apiKey.length))),
        )
        compose.runOnIdle { assertNull(configs.config) }
        compose.onNodeWithTag("chat-config-apply").performClick()
        compose.onNodeWithTag("chat-config-sheet").assertDoesNotExist()
        compose.onNodeWithTag("chat-config-setup").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(prefill.modelId, configs.config?.modelId)
            assertEquals(prefill.apiKey, configs.config?.apiKey)
        }
        assertEquals(0, fake.calls.get())
    }

    @Test fun keyboardLeavesApplyVisibleAndSystemBackDismissesKeyboardBeforeSheet() {
        show()
        openChatConfig()
        val sheet = sheetView()
        compose.onNodeWithTag("chat-model-id").performScrollTo().performClick()
        compose.waitUntil(5_000) { ViewCompat.getRootWindowInsets(sheet)?.isVisible(WindowInsetsCompat.Type.ime()) == true }
        val apply = compose.onNodeWithTag("chat-config-apply").assertIsDisplayed().fetchSemanticsNode().boundsInWindow
        val imeTop = sheet.rootView.height - ViewCompat.getRootWindowInsets(sheet)!!.getInsets(WindowInsetsCompat.Type.ime()).bottom
        assertTrue("应用按钮应完整位于键盘上方", apply.bottom <= imeTop + 1f)
        compose.onNodeWithTag("chat-effort-MAX").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("chat-catalog-tools").performScrollTo().assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { ViewCompat.getRootWindowInsets(sheet)?.isVisible(WindowInsetsCompat.Type.ime()) != true }
        compose.onNodeWithTag("chat-config-apply").assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { vm.uiState.value.configDraft == null }
        compose.onNodeWithTag("chat-config-apply").assertDoesNotExist()
        compose.onNodeWithTag("chat-screen").assertIsDisplayed()
    }

    @Test fun userBubblesStayWithinWidthAndSessionLabelsAreHidden() {
        val model = "provider/example-model"
        val short = ChatTurn(1, "你好")
        val long = ChatTurn(2, "长消息会自然换行。".repeat(5))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                Box(Modifier.size(320.dp, 480.dp)) {
                    ChatScreen(ChatUiState(modelId = model, turns = listOf(short, long)), onBack = {})
                }
            }
        }
        compose.onNodeWithText(model).assertDoesNotExist()
        compose.onNodeWithText("AI 助手").assertDoesNotExist()
        compose.onNodeWithTag("chat-back").assertIsDisplayed()
        compose.onNodeWithTag("chat-history").assertIsDisplayed()

        val turn = compose.onNodeWithTag("chat-turn-2").fetchSemanticsNode().boundsInRoot
        val shortBubble = compose.onNodeWithTag("chat-user-1").fetchSemanticsNode().boundsInRoot
        val longBubble = compose.onNodeWithTag("chat-user-2").fetchSemanticsNode().boundsInRoot
        assertTrue(shortBubble.width < longBubble.width)
        assertTrue(longBubble.width <= turn.width * 0.85f + 1f)
        assertEquals(turn.right, longBubble.right, 1f)
    }

    @Test fun unreadableConfigRequiresConfirmationBeforeOpeningAnEditableForm() {
        configs.config = LlmConfig("https://example.test/api", "test-key", "unreadable")
        configs.loadError = ConfigStorageException(ConfigFailure.KEY_UNAVAILABLE)
        show(configured = false)
        openChatConfig()
        compose.onNodeWithText("重新配置").performScrollTo().performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.chat_config_cancel)).performClick()
        compose.runOnIdle { assertNotNull(configs.config) }
        compose.onNodeWithText("重新配置").performScrollTo().performClick()
        compose.onNodeWithText("删除并继续").performClick()
        compose.onNodeWithTag("chat-config-sheet").assertIsDisplayed()
        compose.onNodeWithTag("chat-base-url").assertIsEnabled()
        compose.onNodeWithText("重新配置").assertDoesNotExist()
        compose.runOnIdle { assertNull(configs.config); assertEquals(0, fake.calls.get()) }
    }

    @Test fun configurationButtonShowsNewConversationOnlyForChangedConfigWithTurns() {
        show(); send()
        fake.channel.close()
        compose.waitUntil { !vm.uiState.value.isGenerating }
        openChatConfig()
        val apply = compose.onNodeWithTag("chat-config-apply")
        apply.assert(hasText("应用"))
        compose.onNodeWithText("更改配置会清空当前对话。").assertDoesNotExist()
        compose.onNodeWithTag("chat-model-id").performTextInput("-new")
        apply.assert(hasText("应用并开始新对话")).performClick()
        compose.onNodeWithText("想了解模型的哪些方面？").assertIsDisplayed()
        assertEquals(1, fake.calls.get())
    }

    @Test fun loadFailureCanRetryButCannotOverwriteCredentials() {
        configs.loadError = ConfigStorageException(ConfigFailure.KEY_UNAVAILABLE)
        show(configured = false)
        compose.onNodeWithText("无法加密或解密 API Key。", substring = true).assertIsDisplayed()
        compose.onNodeWithText("重试读取").assertIsDisplayed()
        compose.onNodeWithTag("chat-config-setup").assertDoesNotExist()
        openChatConfig()
        assertConfigFormHidden()
        val loadGate = CompletableDeferred<Unit>()
        configs.loadGate = loadGate
        configs.loadError = null
        configs.config = LlmConfig("https://example.test/api", "test-key", "recovered")
        compose.onNodeWithText("重试读取").performScrollTo().performClick()
        compose.onNode(hasText("正在读取配置…") and hasAnyAncestor(hasTestTag("chat-config-sheet")))
            .assertIsDisplayed().assert(politeStatus)
        assertConfigFormHidden()
        loadGate.complete(Unit)
        compose.onNodeWithTag("chat-model-id").assert(hasText("recovered"))
        compose.onNodeWithContentDescription("关闭").performClick()
        compose.onNodeWithTag("chat-config-sheet").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals("recovered", vm.uiState.value.modelId)
            assertEquals(0, fake.calls.get())
        }
    }

    @Test fun savingFailureRetainsDraftAndOldConfigUntilExplicitRetry() {
        show()
        configs.saveError = ConfigStorageException(ConfigFailure.STORAGE)
        val saveGate = CompletableDeferred<Unit>()
        configs.saveGate = saveGate
        openChatConfig()
        compose.onNodeWithTag("chat-model-id").performTextInput("-new")
        compose.onNodeWithTag("chat-config-apply").performClick()
        compose.onNodeWithTag("chat-config-apply").assertIsNotEnabled()
        compose.onNodeWithContentDescription("关闭").assertIsNotEnabled()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag("chat-config-apply").assertIsDisplayed()
        saveGate.complete(Unit)
        compose.onNodeWithText("配置读取或保存失败。", substring = true).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals("model", vm.uiState.value.modelId); assertNotNull(vm.uiState.value.configDraft) }
        configs.saveError = null
        compose.onNodeWithTag("chat-config-apply").performClick()
        compose.runOnIdle { assertNull(vm.uiState.value.configDraft); assertEquals(configs.config!!.modelId, vm.uiState.value.modelId) }
        assertEquals(0, fake.calls.get())
    }

    @Test fun newViewModelRestoresOnlyAppliedConfigWithoutMessagesOrAutomaticRequests() {
        init()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            vm.setInput("private draft")
            vm.openConfig(); vm.editConfig("https://discarded.test", "discarded-key", "discarded-model"); vm.dismissConfig()
        }
        show(configured = false)
        compose.runOnIdle {
            assertEquals("model", vm.uiState.value.modelId)
            assertEquals("", vm.uiState.value.input)
            assertTrue(vm.uiState.value.turns.isEmpty())
            assertEquals(0, fake.calls.get())
        }
        openChatConfig()
        compose.onNodeWithTag("chat-model-id").performScrollTo().assertIsDisplayed().assert(hasText("model"))
    }

    @Test fun configurationErrorAndClearConfirmationRemainReachableAtNarrowLargeFontRtl() {
        var state by mutableStateOf(ChatUiState(
            configDraft = ChatConfigDraft(), configLoadFailed = true, configFailure = ConfigFailure.KEY_UNAVAILABLE,
        ))
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f), LocalLayoutDirection provides LayoutDirection.Rtl) {
                ModelAtlasTheme(dynamicColor = false) {
                    Box(Modifier.requiredSize(320.dp, 640.dp)) {
                        ChatScreen(state, onRequestClearConfig = { state = state.copy(confirmClearConfig = true) },
                            onCancelClearConfig = { state = state.copy(confirmClearConfig = false) })
                    }
                }
            }
        }
        assertConfigFormHidden()
        compose.onNodeWithText("无法加密或解密 API Key。", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("重试读取").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("重新配置").performScrollTo().performClick()
        compose.onNodeWithText("删除并继续").assertIsDisplayed()
        // 弹窗窗口持有焦点且前序用例可能仍显示 IME；直接注入系统返回，避免 Espresso 等待基础窗口焦点。
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("重试读取").assertIsDisplayed()
        assertConfigFormHidden()
    }

    @Test fun credentialsInputAndMessagesAreAbsentFromSavedUiState() {
        val registry = SaveableStateRegistry(restoredValues = null) { true }
        val turn = ChatTurn(1, "private-user-text").also { it.update(ChatReply("private-reply-text", ChatReplyStatus.COMPLETE)) }
        val state = ChatUiState(
            turns = listOf(turn), input = "private-input-text",
            configDraft = ChatConfigDraft("https://example.test/api", "never-save-secret", "model"),
        )
        compose.setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                ModelAtlasTheme(dynamicColor = false) {
                    ModelAtlasScaffold(
                        chatUiState = rememberUpdatedState(state),
                        chatContent = { padding, visible, onBack, _ ->
                            ChatScreen(state, bottomOverlayPadding = padding, isVisible = visible, onBack = onBack)
                        },
                    ) { _, _, _ -> }
                }
            }
        }
        compose.onNodeWithTag("nav-chat").performClick()
        compose.runOnIdle {
            val saved = registry.performSave().toString()
            for (privateText in listOf("never-save-secret", "private-user-text", "private-reply-text", "private-input-text")) {
                assertFalse("敏感文字不能注册到 UI 保存状态", saved.contains(privateText))
            }
        }
    }

    @Test fun recompositionRestorationAndLifecycleRecollectionDoNotRestartGeneration() {
        val restoration = StateRestorationTester(compose)
        var redraw by mutableStateOf(false)
        init()
        restoration.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                ModelAtlasTheme(darkTheme = redraw, dynamicColor = false) {
                    val state = vm.uiState.collectAsStateWithLifecycle()
                    ModelAtlasScaffold(
                        chatUiState = state,
                        onChatInput = vm::setInput,
                        onChatSend = vm::send,
                        onChatStop = vm::stop,
                        chatContent = { padding, visible, onBack, _ ->
                            ChatRoute(bottomOverlayPadding = padding, isVisible = visible, onBack = onBack, viewModel = vm)
                        },
                    ) { _, _, _ -> }
                }
            }
        }
        compose.onNodeWithTag("nav-chat").performClick()
        send()
        fake.channel.trySend(LlmChunk("还在生成"))
        compose.runOnIdle { redraw = true }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { lifecycle.currentState = Lifecycle.State.CREATED }
        compose.runOnIdle { lifecycle.currentState = Lifecycle.State.RESUMED }
        awaitReply(1, "还在生成").assertIsDisplayed()
        assertEquals(1, fake.calls.get())
        assertEquals(1, fake.active.get())
        fake.channel.close()
    }

    @Test fun incomingTextKeepsBottomAnchorButDoesNotPullReaderFromOlderMessages() {
        val turns = List(20) { index -> ChatTurn(index.toLong(), "问题 $index").also {
            it.update(ChatReply("回答 $index\n".repeat(6), ChatReplyStatus.COMPLETE))
        } }
        lateinit var list: LazyListState
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                list = rememberLazyListState()
                ChatScreen(ChatUiState(turns = turns, modelId = "model"), listState = list)
            }
        }
        val first = "追加\n".repeat(30).trimEnd()
        compose.runOnIdle { turns.last().update(ChatReply(first, ChatReplyStatus.STREAMING)) }
        awaitReply(19, first)
        compose.waitUntil(5_000) { !list.canScrollForward }
        compose.onNodeWithTag("chat-messages").performScrollToIndex(10)
        compose.onNodeWithTag("chat-messages").performTouchInput { swipeDown() }
        var index = 0
        var offset = 0
        compose.runOnIdle { index = list.firstVisibleItemIndex; offset = list.firstVisibleItemScrollOffset }
        compose.runOnIdle { turns.last().update(ChatReply(first + "\n" + "追加更多\n".repeat(80), ChatReplyStatus.STREAMING)) }
        compose.runOnIdle { assertEquals(index, list.firstVisibleItemIndex); assertEquals(offset, list.firstVisibleItemScrollOffset) }
    }

    @Test fun readingInsideGrowingLongResponseKeepsPositionAndReturnToLatestResumesFollowing() {
        val turn = ChatTurn(1, "问题").also { it.update(ChatReply("已有内容\n".repeat(150), ChatReplyStatus.STREAMING)) }
        lateinit var list: LazyListState
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                list = rememberLazyListState()
                ChatScreen(ChatUiState(turns = listOf(turn), modelId = "model", isGenerating = true), listState = list)
            }
        }
        awaitReply(1, "已有内容", substring = true)
        compose.waitUntil(5_000) { !list.canScrollForward && list.firstVisibleItemScrollOffset > 0 }
        val latest = compose.onNodeWithTag("chat-return-to-latest")
        latest.assertDoesNotExist()
        compose.onNodeWithTag("chat-messages").performTouchInput { swipeDown() }
        latest.assertIsDisplayed()
        var before = 0
        compose.runOnIdle { before = list.firstVisibleItemScrollOffset; assertTrue(list.canScrollForward) }
        compose.runOnIdle { turn.update(ChatReply("已有内容\n".repeat(150) + "新增内容\n".repeat(100), ChatReplyStatus.STREAMING)) }
        awaitReply(1, "新增内容", substring = true)
        compose.runOnIdle { assertEquals(before, list.firstVisibleItemScrollOffset) }
        latest.performClick()
        compose.waitUntil(5_000) { !list.canScrollForward }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("chat-return-to-latest").fetchSemanticsNodes().isEmpty() }
        val tail = compose.runOnIdle { list.firstVisibleItemScrollOffset }
        compose.runOnIdle { turn.update(ChatReply(turn.reply.value.text + "后续内容\n".repeat(60), ChatReplyStatus.STREAMING)) }
        awaitReply(1, "后续内容", substring = true)
        compose.waitUntil(5_000) { !list.canScrollForward && list.firstVisibleItemScrollOffset > tail }
    }

    @Test fun restoringInsideLongMarkdownDoesNotLoseTheReadingOffsetWhileParsing() {
        val restoration = StateRestorationTester(compose)
        val text = List(100) { "## 第 $it 节\n\n有用的 **Markdown** 内容" }.joinToString("\n\n")
        val turn = ChatTurn(1, "问题").also { it.update(ChatReply(text, ChatReplyStatus.COMPLETE)) }
        lateinit var list: LazyListState
        restoration.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                list = rememberLazyListState()
                ChatScreen(ChatUiState(turns = listOf(turn), modelId = "model"), listState = list)
            }
        }
        awaitReply(1, "第 99 节")
        compose.waitUntil(5_000) { !list.canScrollForward && list.firstVisibleItemScrollOffset > 0 }
        compose.onNodeWithTag("chat-messages").performTouchInput { swipeDown() }
        val before = compose.runOnIdle {
            assertTrue(list.canScrollForward)
            list.firstVisibleItemScrollOffset
        }
        restoration.emulateSavedInstanceStateRestore()
        awaitReply(1, "第 99 节")
        compose.runOnIdle { assertEquals(before, list.firstVisibleItemScrollOffset) }
    }

    @Test fun codeCopyCopiesBodyWithoutFence() {
        show(); send()
        val code = "  fun compass() = \"**代码）**🧭后文\""
        val text = "**完整回答）**后续\n包含换行和 Unicode 🧭\n\n```kotlin\n$code\n```"
        fake.channel.trySend(LlmChunk(text)); fake.channel.close()
        awaitReply(1, code)
        compose.onNodeWithContentDescription("复制代码").performScrollTo().performClick()
        compose.runOnIdle {
            val clipboard = view.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = clipboard.primaryClip!!
            assertEquals(code, clip.getItemAt(0).text.toString())
            assertTrue(clip.description.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        }
    }

    @Test fun narrowLargeFontRtlAndLandscapeKeepLongTextAndControlsReachable() {
        val turn = ChatTurn(1, "长消息\n".repeat(30)).also { it.update(ChatReply("模型完整回答\n".repeat(100), ChatReplyStatus.COMPLETE)) }
        val chat = ChatUiState(turns = listOf(turn), modelId = "model", input = "多行\n输入")
        var landscape by mutableStateOf(false)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, 2f), LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                ModelAtlasTheme(darkTheme = landscape, dynamicColor = false) {
                    // size 遵循宿主真实宽度；requiredSize(640dp) 会把 RTL 发送按钮放到手机屏幕外。
                    Box(Modifier.size(if (landscape) 640.dp else 320.dp, if (landscape) 320.dp else 600.dp)) {
                        ModelAtlasScaffold(
                            chatUiState = rememberUpdatedState(chat),
                            chatContent = { padding, visible, onBack, _ ->
                                ChatScreen(chat, bottomOverlayPadding = padding, isVisible = visible, onBack = onBack)
                            },
                        ) { _, _, _ -> }
                    }
                }
            }
        }
        compose.onNodeWithTag("nav-chat").performClick()
        compose.onNodeWithTag("chat-send").assertIsDisplayed()
        compose.onNodeWithTag("chat-input").assertIsDisplayed()
        awaitReply(1, "模型完整回答", substring = true)
        compose.onNodeWithTag("chat-messages").performScrollToNode(hasText("模型完整回答", substring = true))
        compose.runOnIdle { landscape = true }
        compose.onNodeWithTag("chat-send").assertIsDisplayed()
        compose.onNodeWithTag("chat-input").assertIsDisplayed()
        val screen = compose.onNodeWithTag("chat-screen").fetchSemanticsNode().boundsInRoot
        for (tag in listOf("chat-send", "chat-input")) {
            val bounds = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue("$tag must be fully inside the short window", bounds.left >= screen.left && bounds.right <= screen.right && bounds.bottom <= screen.bottom)
        }
    }

    @Test fun keyboardMorphReversesWhenEmptyAndKeepsMultilineDraftAndSelection() {
        show()
        val imeAnimations = AtomicInteger()
        compose.activityRule.scenario.onActivity { activity ->
            // 可见性在动画结束前就会更新，但系统仍能消费返回。
            activity.findViewById<View>(android.R.id.content).setWindowInsetsAnimationCallback(
                object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                    override fun onPrepare(animation: WindowInsetsAnimation) {
                        if (animation.typeMask and WindowInsets.Type.ime() != 0) imeAnimations.incrementAndGet()
                    }

                    override fun onEnd(animation: WindowInsetsAnimation) {
                        if (animation.typeMask and WindowInsets.Type.ime() != 0) imeAnimations.decrementAndGet()
                    }

                    override fun onProgress(insets: WindowInsets, runningAnimations: List<WindowInsetsAnimation>) = insets
                },
            )
        }
        val plate = compose.onNodeWithTag("glass-navigation-capsule")
        val input = compose.onNodeWithTag("chat-input")
        val back = compose.onNodeWithTag("chat-exit")
        val compact = plate.fetchSemanticsNode().boundsInRoot
        val editorId = input.fetchSemanticsNode().id
        input.performTouchInput { click() }
        compose.waitUntil(5_000) { imeVisible() && imeAnimations.get() == 0 }
        val expanded = plate.fetchSemanticsNode().boundsInRoot
        val docked = back.fetchSemanticsNode().boundsInRoot
        assertTrue(expanded.width > compact.width && expanded.height <= compact.height + 1f)
        assertTrue(docked.right < expanded.right && docked.bottom < expanded.bottom)
        input.assertIsFocused()
        assertEquals(editorId, input.fetchSemanticsNode().id)
        pressBack()
        compose.waitUntil(5_000) { !imeVisible() && imeAnimations.get() == 0 }
        assertEquals(compact, plate.fetchSemanticsNode().boundsInRoot)
        assertEquals(editorId, input.fetchSemanticsNode().id)
        input.assertIsFocused()

        input.performTouchInput { click() }
        compose.waitUntil(5_000) { imeVisible() && imeAnimations.get() == 0 }
        val firstLine = "保留草稿"
        input.performTextInput(firstLine)
        val singleLine = input.fetchSemanticsNode().boundsInRoot
        val send = compose.onNodeWithTag("chat-send").fetchSemanticsNode().boundsInRoot
        assertEquals(expanded.height, plate.fetchSemanticsNode().boundsInRoot.height, 1f)
        assertEquals(docked.width, send.width, 1f)
        assertTrue(singleLine.bottom > send.top && singleLine.right <= send.left)
        input.performSemanticsAction(SemanticsActions.SetSelection) { it(firstLine.length, firstLine.length, false) }
        input.performTextInput("\n第二行")
        input.performSemanticsAction(SemanticsActions.SetSelection) { it(1, 3, false) }
        val imeTop = view.height - ViewCompat.getRootWindowInsets(view)!!.getInsets(WindowInsetsCompat.Type.ime()).bottom
        assertTrue("整条输入栏应在 IME 上方", plate.fetchSemanticsNode().boundsInRoot.bottom <= imeTop + 1f)
        pressBack()
        compose.waitUntil(5_000) { !imeVisible() && imeAnimations.get() == 0 }
        assertEquals(expanded.width, plate.fetchSemanticsNode().boundsInRoot.width, 1f)
        assertEquals(editorId, input.fetchSemanticsNode().id)
        input.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(1, 3)))
        compose.runOnIdle { assertEquals(0, exits); assertEquals("保留草稿\n第二行", vm.uiState.value.input) }
        pressBack()
        compose.runOnIdle { assertEquals(1, exits) }
    }

    @Test fun leavingTabStopsUnderlyingRequestAndReentryDoesNotRestartIt() {
        init()
        var visible by mutableStateOf(true)
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) { ChatRoute(isVisible = visible, viewModel = vm) }
        }
        // 输入栏已迁到共享底栏；此用例只验证离屏停止与重入状态，直接驱动 ViewModel。
        compose.runOnIdle { vm.setInput("问题\n第二行"); vm.send() }
        compose.waitUntil { fake.calls.get() == 1 }
        fake.channel.trySend(LlmChunk("保留部分回复"))
        awaitReply(1, "保留部分回复").assertIsDisplayed()
        compose.runOnIdle { visible = false }
        compose.waitUntil { fake.active.get() == 0 }
        compose.runOnIdle { assertEquals(ChatReplyStatus.STOPPED, vm.uiState.value.turns.single().reply.value.status); visible = true }
        awaitReply(1, "保留部分回复").assertIsDisplayed()
        assertEquals(1, fake.calls.get())
    }

    @Test fun offscreenConfigurationDoesNotOpenAWindowAndDraftReturnsOnReentry() {
        init()
        var visible by mutableStateOf(false)
        compose.runOnIdle { vm.openConfig() }
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) { ChatRoute(isVisible = visible, viewModel = vm) }
        }
        compose.onNodeWithTag("chat-config-apply").assertDoesNotExist()
        compose.runOnIdle { visible = true }
        compose.onNodeWithTag("chat-config-apply").assertIsDisplayed()
        compose.runOnIdle { visible = false }
        compose.onNodeWithTag("chat-config-apply").assertDoesNotExist()
    }

    private lateinit var owner: LifecycleOwner
    private val politeStatus = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
    private fun init(
        configured: Boolean = true,
        tools: Set<LlmTool> = emptySet(),
        prefill: LlmConfigPrefill = LlmConfigPrefill { null },
    ) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            owner = object : LifecycleOwner { override val lifecycle = LifecycleRegistry(this) }
            lifecycle = owner.lifecycle as LifecycleRegistry
            lifecycle.currentState = Lifecycle.State.RESUMED
            vm = ChatViewModel(chatOrchestrator(fake, tools), configs, prefill, MemoryChatHistoryRepository(), Clock.systemUTC())
            store.put("chat", vm)
            if (configured) configure()
        }
    }
    private fun show(
        configured: Boolean = true,
        tools: Set<LlmTool> = emptySet(),
        prefill: LlmConfigPrefill = LlmConfigPrefill { null },
    ) {
        init(configured, tools, prefill)
        compose.setContent {
            view = LocalView.current
            val state = vm.uiState.collectAsStateWithLifecycle()
            ModelAtlasTheme(dynamicColor = false) {
                // 输入栏由共享底栏提供，页面本身不再包含第二套编辑器。
                ModelAtlasScaffold(
                    chatUiState = state,
                    onChatInput = vm::setInput,
                    onChatSend = vm::send,
                    onChatStop = vm::stop,
                    onChatClosed = { exits++; vm.stop() },
                    chatContent = { padding, visible, onBack, _ ->
                        ChatRoute(bottomOverlayPadding = padding, isVisible = visible, onBack = onBack, viewModel = vm)
                    },
                ) { _, _, _ -> }
            }
        }
        compose.onNodeWithTag("nav-chat").performClick()
        compose.onNodeWithTag("chat-screen").assertIsDisplayed()
    }
    private fun openChatConfig() {
        compose.onNodeWithTag("chat-history").assertIsEnabled().performClick()
        compose.onNodeWithTag("chat-config").assertIsEnabled().performClick()
    }

    private fun configure() {
        vm.openConfig(); vm.editConfig("https://example.test/api", "test-key", "model"); vm.applyConfig()
    }
    private fun send() {
        compose.onNodeWithTag("chat-input").performTextInput("问题\n第二行")
        compose.onNodeWithTag("chat-send").performClick()
        compose.waitUntil { fake.calls.get() == 1 }
    }
    private fun awaitReply(id: Long, text: String, substring: Boolean = false): androidx.compose.ui.test.SemanticsNodeInteraction {
        val matcher = hasText(text, substring = substring) and hasAnyAncestor(hasTestTag("chat-reply-$id"))
        compose.waitUntil(5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        return compose.onNode(matcher)
    }
    private fun imeVisible() = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    private fun sheetView(): View =
        (compose.onNodeWithTag("chat-config-sheet").fetchSemanticsNode().root as ViewRootForTest).view

    private fun assertConfigFormHidden() {
        for (tag in listOf("chat-protocol", "chat-base-url", "chat-api-key", "chat-model-id", "chat-reasoning-effort", "chat-config-apply")) {
            compose.onNodeWithTag(tag).assertDoesNotExist()
        }
    }

    private class MemoryConfigs : LlmConfigRepository {
        var config: LlmConfig? = null
        var loadError: Exception? = null
        var saveError: Exception? = null
        var loadGate: CompletableDeferred<Unit>? = null
        var saveGate: CompletableDeferred<Unit>? = null
        override suspend fun load(): LlmConfig? { loadGate?.await(); loadError?.let { throw it }; return config }
        override suspend fun save(config: LlmConfig) { saveGate?.await(); saveError?.let { throw it }; this.config = config }
        override suspend fun clear() { config = null }
    }

    private class FakeClient : LlmClient {
        val calls = AtomicInteger()
        val active = AtomicInteger()
        lateinit var lastRequest: LlmRequest
        lateinit var channel: Channel<LlmChunk>
        override suspend fun complete(config: LlmConfig, request: LlmRequest): LlmResponse = error("stream only")
        override fun stream(config: LlmConfig, request: LlmRequest) = flow {
            lastRequest = request
            val input = Channel<LlmChunk>(Channel.UNLIMITED)
            channel = input
            calls.incrementAndGet(); active.incrementAndGet()
            try { for (delta in input) emit(delta) } finally { active.decrementAndGet(); input.cancel() }
        }
    }
}

internal fun chatOrchestrator(client: LlmClient, tools: Set<LlmTool> = emptySet()) =
    ChatOrchestrator(client, ToolExecutor(ToolRegistry(tools), Dispatchers.IO), Clock.systemUTC())
