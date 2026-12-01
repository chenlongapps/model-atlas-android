package io.github.chenlongapps.modelatlas.ui.chat

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import io.github.chenlongapps.modelatlas.ai.history.decodeReply
import io.github.chenlongapps.modelatlas.ai.tools.ApiPriceRow
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.data.model.AppearanceSettings
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelParameters
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.model.ThemeColorSource
import io.github.chenlongapps.modelatlas.ui.benchmark.benchmarkChartRange
import io.github.chenlongapps.modelatlas.ui.benchmark.formatChartTick
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import java.math.BigDecimal
import java.util.Locale
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AssistantDataScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun allComponentsRenderWithLargeFontsInNarrowDarkRtlChat() {
        val lead = ChatContentBlock.Markdown("## 原生数据概览")
        val conclusion = ChatContentBlock.Markdown("查询结果说明")
        val model = ModelSummary("lab/long", "长名称模型 Long Model", contextLimitTokens = 128_000)
        val detailModel = "lab/detail"
        val blocks = listOf(
            lead,
            ChatContentBlock.Data(AssistantDataComponent.ModelList(listOf(model))),
            ChatContentBlock.Markdown("详细参数如下"),
            ChatContentBlock.Data(AssistantDataComponent.ModelDetail(detailModel, "详情模型",
                ModelDetailMetadata(contextLimitTokens = 128_000), "MIT", ModelParameters(BigDecimal("16.75")))),
            ChatContentBlock.Data(AssistantDataComponent.BenchmarkRanking(
                BenchmarkBoard("board", "coding-v1", "编程榜单", "1", "accuracy", "percent", "coding", null,
                    true, 0.0, 100.0, rankings = listOf(
                        BenchmarkBoardEntry("score", model.id, model.name, "lab", 91.2, null, 1),
                    )),
            )),
            ChatContentBlock.Data(AssistantDataComponent.BenchmarkScores(listOf(
                BenchmarkScoreRow(model.id, model.name, ModelBenchmark("文字成绩", null, scoreText = "899 ± 18",
                    unit = "points", version = "v2")),
            ))),
            ChatContentBlock.Data(AssistantDataComponent.ApiPriceComparison(listOf(
                ApiPriceRow(model.id, model.name, "示例服务商", "catalog/provider/long-service-identifier",
                    ModelDetailPrice(input = 0.0)),
            ))),
            conclusion,
        )
        val turn = ChatTurn(1, "目录内容").also { it.update(ChatReply(blocks, ChatReplyStatus.COMPLETE)) }
        val clicks = mutableListOf<String>()
        compose.setContent {
            ModelAtlasTheme(darkTheme = true, dynamicColor = true) {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, 2f),
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                ) {
                    Box(Modifier.width(320.dp)) {
                        ChatScreen(ChatUiState(turns = listOf(turn), modelId = "model"), onOpenModel = { clicks += it.identity.id })
                    }
                }
            }
        }
        awaitText(lead.text.removePrefix("## "))
        compose.onNodeWithText(lead.text.removePrefix("## ")).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("model:${model.id}").performScrollTo().performClick()
        compose.onNodeWithText("详细参数如下").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("model:$detailModel").performScrollTo().performClick()
        val parameters = hasAnyAncestor(hasTestTag("chat-data:model_detail")) and hasText("16.75B")
        compose.onNode(parameters, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("编程榜单").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("benchmark-fill:${model.id}", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("899 ± 18 points", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("版本：v2").assertDoesNotExist()
        compose.onNodeWithTag("assistant-score-row:0").performScrollTo().assertHeightIsAtLeast(48.dp)
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("版本：v2").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("API 基础价格").performScrollTo().assertIsDisplayed()
        val serviceId = compose.onNodeWithText("服务 ID：catalog/provider/long-service-identifier")
        serviceId.assertDoesNotExist()
        compose.onNodeWithTag("assistant-price-row:0").performScrollTo().assertHeightIsAtLeast(48.dp)
            .performSemanticsAction(SemanticsActions.OnClick)
        serviceId.performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("输入：0", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("输出：暂无数据", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(conclusion.text).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(model.id, detailModel), clicks) }
    }

    @Test fun rankingCardOmitsExplanatoryCaptionsWhileKeepingScaleForAccessibility() {
        val entries = listOf(
            BenchmarkBoardEntry("s1", "lab/a", "Atlas Pro", "lab", 92.5, null, rank = 1),
            BenchmarkBoardEntry("s2", "lab/b", "Atlas Lite", "lab", 88.1, null, rank = 2),
            BenchmarkBoardEntry("s3", "lab/c", "Atlas Open 7B", "lab", 76.4, null, rank = 3),
        )
        val board = BenchmarkBoard("ranking", "demo", "编程榜单", "1.0", "accuracy", "%", "coding", null,
            true, 0.0, 100.0, rankings = entries)
        val range = benchmarkChartRange(entries.mapNotNull { it.score })
        val start = "${formatChartTick(range.start)}%"
        val end = "${formatChartTick(range.end)}%"
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                AssistantDataRenderer(AssistantDataComponent.BenchmarkRanking(board), onOpenModel = null)
            }
        }
        compose.onNodeWithText("编程榜单").assertIsDisplayed()
        compose.onNodeWithTag("benchmark-fill:lab/a", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("图表范围 $start 至 $end；柱长按局部刻度绘制，不代表绝对比例",
            useUnmergedTree = true).assertIsDisplayed()
        for (text in listOf("各模型最高成绩 · 版本／配置可能不同", "局部刻度 · 非零起点", "局部刻度")) {
            compose.onNodeWithText(text).assertDoesNotExist()
        }
    }

    @Test fun finishedCardKeepsItsNodeAndReadingOffsetAsTheMarkdownTailGrows() {
        val card = ChatContentBlock.Data(AssistantDataComponent.ModelList(listOf(ModelSummary("lab/model", "示例模型"))))
        val prefix = listOf(ChatContentBlock.Markdown("前言"), card)
        val initialTail = ChatContentBlock.Markdown("初始内容\n\n".repeat(45))
        val turn = ChatTurn(1, "问题").also {
            it.update(ChatReply(prefix + initialTail, ChatReplyStatus.STREAMING))
        }
        lateinit var list: LazyListState
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                list = rememberLazyListState()
                ChatScreen(ChatUiState(turns = listOf(turn), modelId = "model", isGenerating = true), listState = list)
            }
        }
        awaitText("前言")
        compose.waitUntil(5_000) { !list.canScrollForward && list.firstVisibleItemScrollOffset > 0 }
        compose.onNodeWithTag("chat-messages").performTouchInput { swipeDown() }
        compose.onNodeWithTag("chat-return-to-latest").assertIsDisplayed()
        val node = compose.onNodeWithTag("model:lab/model")
        node.performScrollTo().assertIsDisplayed()
        val before = node.fetchSemanticsNode()
        val anchor = compose.runOnIdle { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
        compose.runOnIdle {
            val newTail = ChatContentBlock.Markdown(initialTail.text + "新增内容\n\n".repeat(45))
            turn.update(ChatReply(prefix + newTail, ChatReplyStatus.STREAMING))
        }
        awaitText("新增内容")
        compose.runOnIdle { assertEquals(anchor, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset) }
        val after = node.fetchSemanticsNode()
        assertEquals(before.id, after.id)
        assertEquals(before.boundsInRoot, after.boundsInRoot)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun widePriceTableAlignsMultipleModelsUnderAccessibleColumnHeaders() {
        val data = AssistantDataComponent.ApiPriceComparison(listOf(
            ApiPriceRow("lab/a", "Model A", "Provider A", "service/a", ModelDetailPrice(input = 0.0, output = 2.0)),
            ApiPriceRow("lab/b", "Model B", "Provider B", "service/b", ModelDetailPrice(input = 0.5)),
        ))
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(660.dp, 450.dp))) {
                ModelAtlasTheme(darkTheme = false, dynamicColor = false) {
                    AssistantDataRenderer(data, onOpenModel = null)
                }
            }
        }
        val inputHeader = compose.onNodeWithText("输入").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val firstPrice = compose.onNodeWithText("输入：0", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val secondPrice = compose.onNodeWithText("输入：0.5", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val outputHeader = compose.onNodeWithText("输出").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val output = compose.onNodeWithText("输出：暂无数据", useUnmergedTree = true)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(inputHeader.right, firstPrice.right, 1f)
        assertEquals(inputHeader.right, secondPrice.right, 1f)
        assertEquals(outputHeader.right, output.right, 1f)
        assertTrue(inputHeader.right < outputHeader.left)
        assertTrue(inputHeader.top < firstPrice.top && firstPrice.top < secondPrice.top)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun oldJsonKeepsReplyOrderAndRestoresOnlyTheRowsOpenedInThisView() {
        val turn = ChatTurn(5, "Archived question").also { it.update(decodeReply(legacyReply)) }
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(600.dp, 850.dp))) {
                ModelAtlasTheme(dynamicColor = false) {
                    ChatScreen(ChatUiState(turns = listOf(turn), modelId = "model"))
                }
            }
        }
        awaitText("Archived lead")
        awaitText("Archived middle")
        awaitText("Archived conclusion")
        val logicalOrder = listOf(
            compose.onNodeWithText("Archived lead"),
            compose.onNodeWithTag("chat-data:benchmark_scores"),
            compose.onNodeWithText("Archived middle"),
            compose.onNodeWithTag("chat-data:api_price_comparison"),
            compose.onNodeWithText("Archived conclusion"),
        ).map { it.fetchSemanticsNode().positionInRoot.y }
        assertTrue(logicalOrder.zipWithNext().all { (earlier, later) -> earlier < later })
        compose.onNodeWithText("899 ± 18 points", useUnmergedTree = true).assertIsDisplayed()
        val scoreDetails = compose.onNodeWithText("版本：v2")
        val serviceDetails = compose.onNodeWithText("服务 ID：provider/shared-atlas-service")
        scoreDetails.assertDoesNotExist()
        serviceDetails.assertDoesNotExist()
        compose.onNodeWithText("输入：0", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("输出：0.0000000123", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Historical provider A", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Historical provider B", useUnmergedTree = true).assertIsDisplayed()
        val first = compose.onNodeWithTag("assistant-price-row:0")
        val second = compose.onNodeWithTag("assistant-price-row:1")
        assertEquals("已收起", first.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        first.performClick()
        serviceDetails.assertIsDisplayed()
        assertEquals("已收起", second.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        compose.onNodeWithTag("assistant-score-row:0").performClick()
        scoreDetails.assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        scoreDetails.assertIsDisplayed()
        serviceDetails.assertIsDisplayed()
        first.performClick()
        serviceDetails.assertDoesNotExist()
        second.performClick()
        serviceDetails.assertIsDisplayed()
    }

    @Test fun englishPriceLabelsAndKeyboardOperateWithCustomTheme() {
        val data = AssistantDataComponent.ApiPriceComparison(listOf(
            ApiPriceRow("openai/atlas", "Atlas Model", "A long international research and development provider",
                "catalog/provider/atlas-pro/extended-capabilities/preview-2026-02-01", ModelDetailPrice(input = 0.0000000123)),
        ))
        lateinit var inputMode: InputModeManager
        compose.setContent {
            inputMode = LocalInputModeManager.current
            val context = LocalContext.current
            val configuration = Configuration(LocalConfiguration.current).apply { setLocale(Locale.ENGLISH) }
            CompositionLocalProvider(
                LocalConfiguration provides configuration,
                LocalContext provides context.createConfigurationContext(configuration),
            ) {
                ModelAtlasTheme(darkTheme = true, appearance = AppearanceSettings(
                    colorSource = ThemeColorSource.Custom, customHue = 190f,
                )) {
                    Box(Modifier.width(320.dp)) { AssistantDataRenderer(data, onOpenModel = null) }
                }
            }
        }
        compose.onNodeWithText("API base prices").assertIsDisplayed()
        compose.onNodeWithText("$/1M tokens").assertIsDisplayed()
        val row = compose.onNodeWithTag("assistant-price-row:0")
        val provider = compose.onNodeWithText(data.rows.single().providerName, useUnmergedTree = true).assertIsDisplayed()
        val amount = compose.onNodeWithText("Input: 0.0000000123", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(provider.fetchSemanticsNode().boundsInRoot.bottom < amount.fetchSemanticsNode().boundsInRoot.top)
        val semantics = row.fetchSemanticsNode().config
        assertEquals("Show service ID", semantics[SemanticsActions.OnClick].label)
        assertTrue(semantics[SemanticsProperties.Text].map { it.text }.containsAll(
            listOf("Atlas Model", data.rows.single().providerName, "Input: 0.0000000123", "Output: No data"),
        ))
        compose.runOnIdle { assertTrue(inputMode.requestInputMode(InputMode.Keyboard)) }
        row.performSemanticsAction(SemanticsActions.RequestFocus)
        row.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithText("Service ID: ${data.rows.single().offeringId}").assertIsDisplayed()
        assertEquals("Hide service ID", row.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        row.performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithText("Service ID: ${data.rows.single().offeringId}").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun multiModelBarsShareWidthAndConflictingOrMissingEvidenceStaysTextual() {
        val score = ModelBenchmark("编程评测", 65.0, benchmarkId = "coding", version = "v1",
            metric = "accuracy", unit = "%", harness = "runner-a", dataset = "suite", variant = "standard",
            reasoningEffort = "high", toolsEnabled = false, sourceType = "model", date = "2026-01-01",
            higherIsBetter = true)
        val data = AssistantDataComponent.BenchmarkScores(listOf(
            BenchmarkScoreRow("openai/a", "Model With a Long Name", score),
            BenchmarkScoreRow("google/b", "Model B", score.copy(score = 0.0)),
            BenchmarkScoreRow("anthropic/c", "Model C", score.copy(harness = "runner-b")),
            BenchmarkScoreRow("google/b", "Model B", score.copy(name = "样例", benchmarkId = "test",
                score = null, scoreText = "899 ± 18", sourceType = "test", version = null)),
        ))
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 850.dp))) {
                ModelAtlasTheme(dynamicColor = true) { AssistantDataRenderer(data, onOpenModel = null) }
            }
        }
        val firstBar = compose.onNodeWithTag("assistant-score-bar:openai/a").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val secondBar = compose.onNodeWithTag("assistant-score-bar:google/b").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(firstBar.left, secondBar.left, 1f)
        assertEquals(firstBar.right, secondBar.right, 1f)
        compose.onNodeWithTag("assistant-score-bar:anthropic/c").assertDoesNotExist()
        compose.onNodeWithText("0.0%").assertIsDisplayed()
        compose.onNodeWithText("Harness：runner-a").assertIsDisplayed()
        compose.onNodeWithText("Harness：runner-b").assertIsDisplayed()
        compose.onNodeWithText("评测条件未确认").assertIsDisplayed()
        compose.onNodeWithText("虚构测试数据").assertIsDisplayed()
        compose.onNodeWithText("899 ± 18%").assertIsDisplayed()
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private val legacyReply = """
        {
          "status": "COMPLETE",
          "blocks": [
            {"type": "markdown", "text": "Archived lead"},
            {"type": "data", "component": {"type": "benchmark_scores", "rows": [
              {"modelId": "openai/archived", "modelName": "Archived Atlas", "benchmark": {
                "name": "Archived evaluation", "score": null, "metric": "elo", "source": null,
                "date": null, "version": "v2", "variant": null, "dataset": null, "harness": null,
                "unit": "points", "higherIsBetter": null, "reasoningEffort": null, "toolsEnabled": null,
                "sourceType": "model", "description": null, "scoreText": "899 ± 18",
                "benchmarkId": null, "benchmarkDefinitionVersion": null
              }}
            ]}},
            {"type": "markdown", "text": "Archived middle"},
            {"type": "data", "component": {"type": "api_price_comparison", "rows": [
              {"modelId": "openai/archived", "modelName": "Archived Atlas", "providerName": "Historical provider A",
               "offeringId": "provider/shared-atlas-service", "basePrice": {
                 "input": 0.0, "output": 0.0000000123, "cacheRead": 1.0, "cacheWrite": null,
                 "reasoning": null, "inputAudio": null, "outputAudio": null, "tiers": null
               }},
              {"modelId": "openai/archived", "modelName": "Archived Atlas", "providerName": "Historical provider B",
               "offeringId": "provider/shared-atlas-service", "basePrice": null}
            ]}},
            {"type": "markdown", "text": "Archived conclusion"}
          ]
        }
    """.trimIndent()
}
