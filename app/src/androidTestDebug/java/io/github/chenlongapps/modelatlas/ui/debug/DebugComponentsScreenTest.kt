package io.github.chenlongapps.modelatlas.ui.debug

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso.pressBack
import io.github.chenlongapps.modelatlas.ai.tools.ApiPriceRow
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.repository.BenchmarkRepository
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import io.github.chenlongapps.modelatlas.ui.ModelAtlasScaffold
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Rule
import org.junit.Test

class DebugComponentsScreenTest {
    @get:Rule val compose = createComposeRule()
    private val info = DebugDeviceInfo(
        "1.0-debug", 1, "io.github.chenlongapps.modelatlas.debug", true, "Google", "Pixel Test", "17", 37,
    )
    private val model = ModelSummary("atlas/one", "Local Atlas One")
    private val score = ModelBenchmark("Local evaluation", 92.5, unit = "%")
    private val scoreRow = BenchmarkScoreRow(model.id, model.name, score)
    private val loaded = DebugComponentsUiState.Loaded(mapOf(
        DebugComponentSection.MODEL_LIST to AssistantDataComponent.ModelList(listOf(model)),
        DebugComponentSection.MODEL_DETAIL to AssistantDataComponent.ModelDetail(
            model.id, model.name, ModelDetailMetadata(contextLimitTokens = 32_768), null, null,
        ),
        DebugComponentSection.BENCHMARK_RANKING to AssistantDataComponent.BenchmarkRanking(BenchmarkBoard(
            "evaluation-v1", "evaluation", score.name, "1", "accuracy", "%", null, null, true, 0.0, 100.0,
            listOf(BenchmarkBoardEntry("1", model.id, model.name, model.lab, score.score, null, 1)),
        )),
        DebugComponentSection.BENCHMARK_SCORES_SINGLE to AssistantDataComponent.BenchmarkScores(listOf(scoreRow)),
        DebugComponentSection.BENCHMARK_SCORES_MULTI to AssistantDataComponent.BenchmarkScores(listOf(
            scoreRow, BenchmarkScoreRow("atlas/two", "Local Atlas Two", score.copy(score = 88.0)),
        )),
        DebugComponentSection.API_PRICE_COMPARISON to AssistantDataComponent.ApiPriceComparison(listOf(
            ApiPriceRow(model.id, model.name, "Provider", "atlas/one", ModelDetailPrice(input = 0.0)),
        )),
    ))
    private val viewModels = ViewModelStore()

    @After fun clearViewModels() { viewModels.clear() }

    @Test fun catalogMotionPreviewUsesLocalRowsAndReturnsToLab() {
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) { DebugScreen(DebugUiState(), info, {}, {}, {}) }
        }
        compose.onNodeWithTag("debug-motion-entry").performClick()
        compose.onNodeWithText("目录动效").performClick()
        compose.onNodeWithText("新增").performClick()
        compose.onNodeWithTag("model:lab/40").assertIsDisplayed()
        compose.onNodeWithText("下架").performClick()
        compose.onNodeWithTag("model:lab/40").assertDoesNotExist()
        pressBack()
        compose.onNodeWithText("目录动效").assertIsDisplayed()
        // 透镜时钟会持续请求下一帧，手动推进到实验室完成布局。
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("透镜动效").performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithTag("lens-lab").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("动画实验室").assertIsDisplayed()
        pressBack()
        compose.onNodeWithTag("debug-motion-entry").assertIsDisplayed()
    }

    @Test fun allNativeComponentTypesRenderFromLoadedSamples() {
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) { DebugComponentsScreen(loaded, onBack = {}, onRetry = {}) }
        }
        DebugComponentSection.entries.forEach { section ->
            compose.onNodeWithTag("debug-components-content")
                .performScrollToNode(hasTestTag("debug-component-${section.id}"))
            compose.onNodeWithTag("debug-component-${section.id}").assertIsDisplayed()
            compose.onNode(hasTestTag("chat-data:${section.type.wireName}") and
                hasAnyAncestor(hasTestTag("debug-component-${section.id}"))).assertExists()
        }
    }

    @Test fun componentsPageReadsLocalDataAfterRetryAndBackRestoresDebug() {
        val models = object : ModelRepository {
            private var reads = 0

            override fun observeModels() = if (reads++ == 0) throw IOException("Local read failed") else flowOf(listOf(model))
            override fun observeModelDetail(id: String, reconcileBenchmarks: Boolean) = flowOf<ModelDetail?>(null)
            override suspend fun hasLocalCatalog(): Boolean = error("Unexpected initialization")
            override suspend fun refresh(): Boolean = error("Unexpected refresh")
        }
        val benchmarks = object : BenchmarkRepository {
            override fun observeBoards(reconcileBenchmarks: Boolean) = flowOf(emptyList<BenchmarkBoard>())
        }
        val viewModel = DebugComponentsViewModel(models, benchmarks, Dispatchers.IO)
        viewModels.put("components", viewModel)
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelAtlasScaffold(
                    debugContent = { _, back, openDatabase, openComponents ->
                        DebugScreen(
                            DebugUiState(), info, {}, {}, back,
                            onOpenDatabase = openDatabase, onOpenComponents = openComponents,
                        )
                    },
                    componentsContent = { close -> DebugComponentsRoute(close, viewModel) },
                ) { _, _, _ -> }
            }
        }
        openDebug()
        compose.onNodeWithTag("debug-content").performScrollToNode(hasTestTag("debug-components-entry"))
        compose.onNodeWithTag("debug-components-entry").performClick()
        compose.onNodeWithTag("debug-components-screen").assertIsDisplayed()
        compose.waitUntil { compose.onAllNodes(hasText("读取本机目录失败")).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText("重试").performClick()
        compose.waitUntil { compose.onAllNodes(hasText(model.name)).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText(model.name).assertIsDisplayed()
        val priceSection = hasTestTag("debug-component-api_price_comparison")
        val emptyPrice = hasText("暂无可展示的数据") and hasAnyAncestor(priceSection)
        compose.onNodeWithTag("debug-components-content").performScrollToNode(emptyPrice)
        compose.onNode(emptyPrice).assertIsDisplayed()
        compose.onNodeWithTag("chat-data:api_price_comparison").assertDoesNotExist()
        pressBack()
        compose.onNodeWithTag("debug-screen").assertIsDisplayed()
        compose.onNodeWithTag("debug-components-screen").assertDoesNotExist()
        pressBack()
        compose.onNodeWithTag("nav-settings").assertIsSelected()
    }

    @Test fun narrowDarkRtlLargeFontStillShowsEveryType() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, 2f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                ModelAtlasTheme(darkTheme = true, dynamicColor = false) {
                    Box(Modifier.width(320.dp)) { DebugComponentsScreen(loaded, onBack = {}, onRetry = {}) }
                }
            }
        }
        DebugComponentSection.entries.forEach { section ->
            compose.onNodeWithTag("debug-components-content")
                .performScrollToNode(hasTestTag("debug-component-${section.id}"))
            compose.onNodeWithTag("debug-component-${section.id}").assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("返回").assertIsDisplayed()
    }

    private fun openDebug() {
        compose.onNodeWithTag("nav-settings").performClick().assertIsSelected()
        compose.onNodeWithTag("settings-content").performScrollToNode(hasTestTag("settings-debug"))
        compose.onNodeWithTag("settings-debug").assertIsDisplayed().performClick()
    }
}
