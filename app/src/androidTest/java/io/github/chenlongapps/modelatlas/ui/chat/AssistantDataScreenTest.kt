package io.github.chenlongapps.modelatlas.ui.chat

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import io.github.chenlongapps.modelatlas.ai.tools.ApiPriceRow
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelParameters
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import java.math.BigDecimal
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
                    Box(Modifier.width(300.dp)) {
                        ChatScreen(ChatUiState(turns = listOf(turn), modelId = "model"), onOpenModel = { clicks += it })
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
        compose.onNodeWithText("899 ± 18 points").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("版本：v2").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("API 基础价格").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("catalog/provider/long-service-identifier", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("$0.00").performScrollTo().assertIsDisplayed()
        compose.onNode(hasAnyAncestor(hasTestTag("chat-data:api_price_comparison")) and hasText("暂无数据"))
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(conclusion.text).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(model.id, detailModel), clicks) }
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
        val firstPrice = compose.onNodeWithContentDescription("输入：$0.00").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val secondPrice = compose.onNodeWithContentDescription("输入：$0.50").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(inputHeader.left, firstPrice.left, 1f)
        assertEquals(inputHeader.left, secondPrice.left, 1f)
        assertTrue(inputHeader.top < firstPrice.top && firstPrice.top < secondPrice.top)
        compose.onNodeWithContentDescription("输出：暂无数据").assertIsDisplayed()
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }
}
