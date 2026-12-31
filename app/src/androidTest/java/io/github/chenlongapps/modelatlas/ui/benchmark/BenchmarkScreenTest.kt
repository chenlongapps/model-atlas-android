package io.github.chenlongapps.modelatlas.ui.benchmark

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.pressBack
import io.github.chenlongapps.modelatlas.ui.ModelAtlasScaffold
import io.github.chenlongapps.modelatlas.ui.modellist.ModelListScreen
import io.github.chenlongapps.modelatlas.ui.modellist.ModelListUiState
import io.github.chenlongapps.modelatlas.ui.modellist.ModelCard
import io.github.chenlongapps.modelatlas.ui.modellist.ModelLogoFallbackTag
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.model.BenchmarkCost
import io.github.chenlongapps.modelatlas.data.model.ModelPriceSummary
import io.github.chenlongapps.modelatlas.data.local.BenchmarkRankingModel
import io.github.chenlongapps.modelatlas.data.local.BenchmarkRankingRecord
import io.github.chenlongapps.modelatlas.data.local.BenchmarkRankingScoreRecord
import io.github.chenlongapps.modelatlas.data.local.entity.BenchmarkDefinitionEntity
import io.github.chenlongapps.modelatlas.data.local.entity.BenchmarkScoreEntity
import io.github.chenlongapps.modelatlas.data.mapper.toBenchmarkBoards
import io.github.chenlongapps.modelatlas.ui.preview.BenchmarkPreviewData
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.testing.saveRegressionScreenshot
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BenchmarkScreenTest {
    @get:Rule val compose = createComposeRule()
    private val board = BenchmarkPreviewData.board
    private val ready = BenchmarkUiState(isLoading = false, boards = listOf(board))

    @Test fun scoreOrderIsIndependentOfCostsAndModelBackRestoresTheBoard() {
        val first = board.rankings[0].copy(cost = BenchmarkCost(10.0, "USD/task"))
        val source = "https://example.org/results"
        val second = board.rankings[1].copy(source = source, variant = "without tools", cost = BenchmarkCost(0.0032, "USD/task", source))
        val alternate = second.copy(scoreId = "another", score = 42.0,
            cost = BenchmarkCost(0.0, "USD/task", "https://example.org/cost"))
        val state = ready.copy(boards = listOf(board.copy(rankings = listOf(first, second, board.rankings[2]),
            otherResults = mapOf(second.modelId to listOf(alternate)))))
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            ModelAtlasScaffold(
                detailContent = { id, _ -> androidx.compose.material3.Text("Detail $id") },
                benchmarkContent = { padding, _, open -> BenchmarkScreen(state, open, bottomOverlayPadding = padding) },
                leaderboardContent = { id, back, open -> BenchmarkLeaderboardScreen(state, id, back, onModelClick = open) },
            ) { _, _, _ -> }
        } }
        compose.onNodeWithTag("nav-benchmarks").performClick()
        compose.onNodeWithTag("benchmark-card:${board.id}").performClick()
        fun verifyOrder() {
            val secondRow = compose.onNodeWithTag("benchmark-result:${second.scoreId}")
            val firstRow = compose.onNodeWithTag("benchmark-result:${first.scoreId}")
            assertTrue(firstRow.fetchSemanticsNode().boundsInRoot.top < secondRow.fetchSemanticsNode().boundsInRoot.top)
            compose.onNodeWithText("按成绩").assertDoesNotExist()
            compose.onNodeWithText("成本从低到高").assertDoesNotExist()
            compose.onNodeWithText("$0.0032", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("每任务成本", substring = true, useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithText("成本未提供", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithContentDescription("每任务成本 $0.0032", substring = true, useUnmergedTree = true).assertIsDisplayed()
        }
        verifyOrder()
        compose.onNodeWithTag("benchmark-result:${second.scoreId}").performClick()
        val sheet = compose.onNodeWithTag("benchmark-configurations")
        compose.onNode(hasText("$0.0032") and hasAnyAncestor(hasTestTag("benchmark-summary"))).assertIsDisplayed()
        compose.onNode(hasText("without tools") and hasAnyAncestor(hasTestTag("benchmark-summary"))).assertIsDisplayed()
        compose.onNodeWithText(source).assertDoesNotExist()
        compose.onNodeWithText("来源").assertDoesNotExist()
        compose.onNodeWithText("查看评测来源").assertDoesNotExist()
        compose.onNodeWithText("$0.00").assertIsDisplayed()
        sheet.performScrollToNode(hasText("查看模型"))
        compose.onNodeWithText("查看模型").performClick()
        compose.onNodeWithText("Detail ${second.modelId}").assertIsDisplayed()
        pressBack()
        sheet.assertDoesNotExist()
        verifyOrder()
        pressBack()
        compose.onNodeWithTag("benchmark-card:${board.id}").performClick()
        verifyOrder()
    }

    @Test fun configurationSheetGroupsSharedConditionsOnceAroundTheRankedConfiguration() {
        val version = "2.3"
        val first = board.rankings[0].copy(version = version, reasoningEffort = "high", cost = BenchmarkCost(10.98, "USD/test"))
        val second = board.rankings[1].copy(version = version, reasoningEffort = "low", cost = BenchmarkCost(9.44, "USD/test"))
        val alternate = second.copy(scoreId = "alt", score = 61.3, reasoningEffort = "max",
            cost = BenchmarkCost(27.3, "USD/test"))
        val state = ready.copy(boards = listOf(board.copy(rankings = listOf(first, second, board.rankings[2]),
            otherResults = mapOf(second.modelId to listOf(alternate)))))
        var opened: String? = null
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            BenchmarkLeaderboardScreen(state, board.id, {}, onModelClick = { opened = it })
        } }
        compose.onNodeWithTag("benchmark-result:${second.scoreId}").performClick()
        val sheet = compose.onNodeWithTag("benchmark-configurations")
        fun inSheet(matcher: SemanticsMatcher) = compose.onNode(matcher and hasAnyAncestor(hasTestTag("benchmark-configurations")))
        // 相同版本只在模型身份处出现一次，配置区不再逐条重复。
        compose.onAllNodes(hasText("Terminal-Bench · $version") and hasAnyAncestor(hasTestTag("benchmark-configurations")))
            .assertCountEquals(1)
        // 摘要与表格各显示一次入榜成绩。
        sheet.performScrollToIndex(0)
        inSheet(hasText(second.modelName)).assertIsDisplayed()
        sheet.performScrollToIndex(1)
        inSheet(hasText("入榜成绩")).assertIsDisplayed()
        inSheet(hasText(requireNotNull(formatBoardScore(second, board.unit))) and
            hasAnyAncestor(hasTestTag("benchmark-summary"))).assertIsDisplayed()
        inSheet(hasText("单次测试成本")).assertIsDisplayed()
        sheet.performScrollToIndex(2)
        inSheet(hasText("配置对比")).assertIsDisplayed()
        sheet.performScrollToNode(hasText("max"))
        inSheet(hasText("$27.30")).assertIsDisplayed()
        sheet.performScrollToNode(hasText("查看模型"))
        inSheet(hasText("查看模型")).assertIsDisplayed()
        saveRegressionScreenshot("benchmark-configuration-sheet")
        inSheet(hasText("查看模型")).performClick()
        compose.runOnIdle { assertEquals(second.modelId, opened) }
    }

    @Test fun narrowLargeFontRtlConfigurationsKeepEveryValueComplete() {
        val board = BenchmarkPreviewData.configurations
        val entry = board.rankings[1]
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f),
                LocalLayoutDirection provides LayoutDirection.Rtl) {
                ModelAtlasTheme(darkTheme = true, dynamicColor = false) {
                    Box(Modifier.width(320.dp).height(640.dp).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                        BenchmarkConfigurations(board, entry, onOpenModel = {})
                    }
                }
            }
        }
        val sheet = compose.onNodeWithTag("benchmark-configurations")
        fun assertComplete(text: String) {
            compose.onNodeWithText(text).assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals("$text 被截断", text.length, layout.getLineEnd(layout.lineCount - 1))
        }
        for (text in listOf(entry.modelName, "Terminal-Bench · 4.0", "入榜成绩", "单次测试成本")) assertComplete(text)
        sheet.performScrollToNode(hasText("配置对比"))
        for (text in listOf("配置对比", "low", "56.3%", "$1.68")) assertComplete(text)
        sheet.performScrollToNode(hasText("查看模型"))
        compose.onNodeWithText("查看模型").assertIsDisplayed()
        saveRegressionScreenshot("benchmark-configuration-sheet-narrow-rtl")
    }

    @Test fun fiveConfigurationsAreOrderedAndAlignedWithLeaderboardBars() {
        val sample = BenchmarkPreviewData.configurations
        compose.setContent { ModelAtlasTheme(darkTheme = false, dynamicColor = false) {
            BenchmarkResultSheet(sample, sample.rankings[1], {}, {})
        } }
        val tops = listOf("low", "medium", "high", "xhigh", "max").map {
            compose.onNode(hasText(it) and !hasAnyAncestor(hasTestTag("benchmark-summary")))
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        }
        assertEquals(tops.sorted(), tops)
        for (column in listOf(listOf("56.3%", "66.1%", "68.0%", "69.2%", "71.7%"),
            listOf("$1.68", "$3.31", "$5.31", "—", "$19.70"))) {
            val ends = column.map {
                compose.onNode(hasText(it) and !hasAnyAncestor(hasTestTag("benchmark-summary")))
                    .fetchSemanticsNode().boundsInRoot.right
            }
            assertEquals(1, ends.distinct().size)
        }
        // 柱条与行同宽，存在文字的数值成绩都绘制；无成本不影响柱条。
        val ranked = sample.rankings[1]
        val barIds = listOf(ranked.scoreId) +
            sample.otherResults.getValue(ranked.modelId).map { it.scoreId }
        val bars = barIds.map {
            compose.onNodeWithTag("benchmark-config-bar:$it", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        assertEquals(5, bars.size)
        assertEquals(1, bars.map { it.width }.distinct().size)
        assertEquals(1, bars.map { it.left }.distinct().size)
        val barHeight = with(compose.density) { 6.dp.toPx() }
        bars.forEach { assertEquals(barHeight, it.height, 1f) }
        // 柱条位于成绩文本下方，右边界与末列金额对齐。
        val score = compose.onNode(hasText("56.3%") and !hasAnyAncestor(hasTestTag("benchmark-summary")))
            .fetchSemanticsNode().boundsInRoot
        val costText = compose.onNode(hasText("$1.68") and !hasAnyAncestor(hasTestTag("benchmark-summary")))
            .fetchSemanticsNode().boundsInRoot
        val lowBar = compose.onNodeWithTag("benchmark-config-bar:low", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(lowBar.top >= score.bottom)
        assertEquals(costText.right, lowBar.right, 1f)
        compose.onNodeWithText("—").assertIsDisplayed()
        compose.onNodeWithText("来源").assertDoesNotExist()
        compose.onNodeWithText("查看评测来源").assertDoesNotExist()
        // 默认字号下五个配置与末尾操作无需滚动。
        compose.onNodeWithText("查看模型").assertIsDisplayed()
        saveRegressionScreenshot("benchmark-five")
    }

    @Test fun lowerRankedScoreKeepsBarsAndMissingCostsHideTheColumn() {
        val entry = board.rankings.first().copy(score = 2.0, variant = "standard")
        val other = entry.copy(scoreId = "alt", score = 10.0, variant = "alternative")
        val sample = board.copy(unit = "ms", higherIsBetter = false, otherResults = mapOf(entry.modelId to listOf(other)))
        compose.setContent { ModelAtlasTheme(darkTheme = true) { BenchmarkResultSheet(sample, entry, {}, {}) } }
        compose.onNode(hasText("2.0 ms") and hasAnyAncestor(hasTestTag("benchmark-summary"))).assertIsDisplayed()
        compose.onNodeWithText("10.0 ms").assertIsDisplayed()
        compose.onNodeWithText("成本", substring = true).assertDoesNotExist()
        // 越低越好也按数值绘制，不反转柱长。
        val ranked = compose.onNodeWithTag("benchmark-config-bar:${entry.scoreId}", useUnmergedTree = true)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val worse = compose.onNodeWithTag("benchmark-config-bar:alt", useUnmergedTree = true)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(ranked.width, worse.width)
        compose.onNodeWithText("查看评测来源").assertDoesNotExist()
        saveRegressionScreenshot("benchmark-dark-no-cost")
    }

    @Test fun singleConfigurationOmitsEmptyFieldsAndTable() {
        val entry = board.rankings.first()
        compose.setContent { ModelAtlasTheme { BenchmarkResultSheet(board.copy(version = null), entry, {}, {}) } }
        compose.onNodeWithText(board.name).assertIsDisplayed()
        compose.onNodeWithText("配置对比").assertDoesNotExist()
        compose.onNodeWithText("成本", substring = true).assertDoesNotExist()
        compose.onNodeWithText("查看模型").assertIsDisplayed()
        saveRegressionScreenshot("benchmark-single")
    }

    @Test fun textScoresKeepTheirTextWithoutBars() {
        val entry = board.rankings.first().copy(score = null, scoreText = "899 ± 18")
        val other = entry.copy(scoreId = "alt", score = null, scoreText = "880 ± 12")
        val sample = board.copy(otherResults = mapOf(entry.modelId to listOf(other)))
        compose.setContent { ModelAtlasTheme { BenchmarkResultSheet(sample, entry, {}, {}) } }
        compose.onNode(hasText("899 ± 18") and hasAnyAncestor(hasTestTag("benchmark-summary"))).assertIsDisplayed()
        compose.onNodeWithText("880 ± 12").assertIsDisplayed()
        compose.onNodeWithTag("benchmark-config-bar:${entry.scoreId}", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("benchmark-config-bar:alt", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun longConfigurationListKeepsTextScoresAndIndependentCostUnits() {
        val entry = board.rankings.first().copy(modelName = "Long model name ".repeat(6), version = "1.0")
        val others = List(40) { index ->
            entry.copy(scoreId = "alt-$index", score = null, scoreText = "$index ± 2",
                variant = "Extended configuration with custom settings $index",
                cost = BenchmarkCost(1.0, if (index % 2 == 0) "USD/task" else "USD/test"))
        }
        val sample = board.copy(otherResults = mapOf(entry.modelId to others))
        compose.setContent { ModelAtlasTheme { BenchmarkResultSheet(sample, entry, {}, {}) } }
        compose.onNodeWithText(entry.modelName).assertIsDisplayed()
        compose.onNodeWithText("单次测试成本").assertDoesNotExist()
        compose.onNodeWithTag("benchmark-configurations").performScrollToNode(hasText("39 ± 2"))
        compose.onNodeWithText(requireNotNull(others.last().variant)).assertIsDisplayed()
        compose.onNodeWithText("39 ± 2").assertIsDisplayed()
        compose.onNodeWithTag("benchmark-config-bar:alt-39", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun overviewUsesPopularityOrderRatherThanAlphabeticalOrderAndOpensCorrectBoard() {
        val boards = listOf(
            BenchmarkDefinitionEntity("alpha", "Alpha", "1", "accuracy", popularity = 0.6),
            BenchmarkDefinitionEntity("zulu", "Zulu", "1", "accuracy", popularity = 0.98),
        ).map { BenchmarkRankingRecord(it, emptyList()) }.toBenchmarkBoards()
        var opened: String? = null
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            BenchmarkScreen(BenchmarkUiState(isLoading = false, boards = boards), onOpen = { opened = it })
        } }
        val popular = compose.onNodeWithTag("benchmark-card:${boards[0].id}")
        val other = compose.onNodeWithTag("benchmark-card:${boards[1].id}")
        assertEquals("zulu", boards.first().benchmarkId)
        assertTrue(popular.fetchSemanticsNode().boundsInRoot.top < other.fetchSemanticsNode().boundsInRoot.top)
        popular.performClick()
        compose.runOnIdle { assertEquals(boards.first().id, opened) }
    }

    @Test fun unversionedDefinitionRetainsLogoWithoutInventingVersion() {
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            val unversioned = board.copy(benchmarkId = "modeldial-writing", version = null, name = "ModelDial Writing")
            BenchmarkIdentity(unversioned)
        } }
        compose.onNodeWithText("ModelDial Writing").assertIsDisplayed()
        compose.onNodeWithTag("benchmark-logo:modeldial-writing").assertIsDisplayed()
        compose.onNodeWithText("版本：", substring = true).assertDoesNotExist()
    }

    @Test fun matchesModelCardSurfaceLogoAndPriceTypographyInBothThemes() {
        val dark = mutableStateOf(false)
        var pixelsPerDp = 0f
        val model = ModelSummary("deepseek/example", "模型卡", price = ModelPriceSummary(
            providerId = "example", providerName = "Provider", isOfficial = true, input = 1.0, output = 2.0,
        ))
        val wide = board.copy(id = "wide", benchmarkId = "automationbench-v1.0.6", name = "AutomationBench", rankings = emptyList())
        compose.setContent { ModelAtlasTheme(darkTheme = dark.value, dynamicColor = false) {
            pixelsPerDp = LocalDensity.current.density
            Column(Modifier.width(400.dp).background(MaterialTheme.colorScheme.surfaceContainerLowest),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ModelCard(model, onOpenDetail = {})
                BenchmarkCard(board, {})
                BenchmarkCard(wide, {})
            }
        } }
        for (isDark in listOf(false, true)) {
            compose.runOnIdle { dark.value = isDark }
            val modelImage = compose.onNodeWithTag("model:${model.id}").captureToImage().toPixelMap()
            val benchmarkImage = compose.onNodeWithTag("benchmark-card:${board.id}").captureToImage().toPixelMap()
            // 顶边中点为同色 surface，无描边；圆角外侧与背景一致，无独立阴影。
            assertEquals(modelImage[modelImage.width / 2, 1], benchmarkImage[benchmarkImage.width / 2, 1])
            assertEquals(modelImage[1, 1], benchmarkImage[1, 1])
            val modelLogo = compose.onNodeWithTag(ModelLogoFallbackTag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val card = compose.onNodeWithTag("benchmark-card:${board.id}").fetchSemanticsNode().boundsInRoot
            val logo = compose.onNodeWithTag("benchmark-catalog-logo:${board.benchmarkId}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val logoImage = compose.onNodeWithTag("benchmark-catalog-logo-image:${board.benchmarkId}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            // 未取得索引时底座尺寸也保持不变。
            val dp = pixelsPerDp
            assertEquals(56f * dp, logo.height, 1f)
            assertEquals(56f * dp, logo.width, 1f)
            assertEquals(modelLogo.width, logoImage.width, 1f)
            assertEquals(modelLogo.height, logoImage.height, 1f)
            assertEquals(16f * dp, logo.left - card.left, 1f)
            assertEquals(16f * dp, logo.top - card.top, 1f)
            val inset = (16f * dp).roundToInt()
            val corner = (2f * dp).roundToInt()
            val insideCorner = (8f * dp).roundToInt()
            val cornerRow = (3f * dp).roundToInt()
            val surface = benchmarkImage[benchmarkImage.width / 2, 1]
            // 通用图使用同样的白底和圆角。
            val modelInsetTop = (12f * dp).roundToInt()
            assertEquals(surface, modelImage[inset + corner, modelInsetTop + corner])
            assertEquals(Color.White, modelImage[inset + insideCorner, modelInsetTop + cornerRow])
            assertEquals(surface, benchmarkImage[inset + corner, inset + corner])
            assertEquals(Color.White, benchmarkImage[inset + insideCorner, inset + cornerRow])
            val first = compose.onNodeWithTag("benchmark-result:a", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertEquals(12f * dp, first.top - logo.bottom, 1f)
            val wordmarkNode = compose.onNodeWithTag("benchmark-catalog-logo:${wide.benchmarkId}", useUnmergedTree = true)
            val wordmark = wordmarkNode.fetchSemanticsNode().boundsInRoot
            assertEquals(56f * dp, wordmark.height, 1f)
            assertEquals(56f * dp, wordmark.width, 1f)
            val wordmarkPixels = wordmarkNode.captureToImage().toPixelMap()
            assertEquals(surface, wordmarkPixels[corner, corner])
            assertEquals(Color.White, wordmarkPixels[insideCorner, cornerRow])
            val wordmarkImage = compose.onNodeWithTag("benchmark-catalog-logo-image:${wide.benchmarkId}", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            assertEquals(logoImage.width, wordmarkImage.width, 1f)
            assertEquals(logoImage.height, wordmarkImage.height, 1f)
            val priceLayouts = mutableListOf<TextLayoutResult>()
            val scoreLayouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("$1", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(priceLayouts) }
            compose.onNodeWithTag("benchmark-score:a", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(scoreLayouts) }
            val priceStyle = priceLayouts.single().layoutInput.style
            val scoreStyle = scoreLayouts.single().layoutInput.style
            assertEquals(priceStyle.fontSize, scoreStyle.fontSize)
            assertEquals(priceStyle.fontWeight, scoreStyle.fontWeight)
            assertEquals(priceStyle.color, scoreStyle.color)
        }
    }

    @Test fun cardKeepsNamedButtonBoundsAndShowsFeedbackUntilRelease() {
        var opens = 0
        compose.setContent { ModelAtlasTheme(dynamicColor = false) { BenchmarkCard(board, { opens++ }) } }
        val card = compose.onNodeWithTag("benchmark-card:${board.id}")
        card.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals("查看完整排行榜", card.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        val before = card.captureToImage().toPixelMap()
        val bounds = card.fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        card.performTouchInput { down(center) }
        try {
            compose.mainClock.advanceTimeBy(120)
            val pressed = card.captureToImage().toPixelMap()
            assertEquals(bounds, card.fetchSemanticsNode().boundsInRoot)
            val x = before.width / 2
            val y = with(compose.density) { 10.dp.roundToPx() }
            assertTrue("Press feedback must be visible inside the card", before[x, y] != pressed[x, y])
            assertEquals(0, opens)
        } finally {
            card.performTouchInput { up() }
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle { assertEquals(1, opens) }
        val released = card.captureToImage().toPixelMap()
        for (y in 0 until before.height step 4) for (x in 0 until before.width step 4) {
            assertEquals("Release must restore the card at $x,$y", before[x, y], released[x, y])
        }
    }

    @Test fun topThreeShowReferenceRangeAndInstitutionColorsInsteadOfRankColors() {
        compose.setContent { ModelAtlasTheme(dynamicColor = false) { BenchmarkScreen(ready, {}) } }
        compose.onNodeWithText("Terminal-Bench").assertIsDisplayed()
        compose.onNodeWithContentDescription("第 1 名，模型 A，分数 72.4%", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("图表范围 55% 至 75%；柱长按局部刻度绘制，不代表绝对比例", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("各模型最高成绩 · 局部刻度").assertDoesNotExist()
        compose.onNodeWithText("4.0.0 · 编程", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("个模型", substring = true, useUnmergedTree = true).assertDoesNotExist()
        for (rank in 1..3) compose.onNodeWithText(rank.toString(), useUnmergedTree = true).assertIsDisplayed()
        for (text in listOf("Top 3", "查看完整排行榜", "版本：4.0.0", board.metric, "55%", "75%")) {
            compose.onNodeWithText(text, useUnmergedTree = true).assertDoesNotExist()
        }
        // 名称与分数同一行，下方柱条占满内容宽度；颜色由机构而非名次决定。
        val bars = board.rankings.map { entry ->
            val name = compose.onNodeWithTag("benchmark-name:${entry.scoreId}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val score = compose.onNodeWithTag("benchmark-score:${entry.scoreId}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val bar = compose.onNodeWithTag("benchmark-bar:${entry.modelId}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(name.right < score.left)
            assertEquals(name.center.y, score.center.y, 1f)
            assertTrue(name.bottom < bar.top)
            assertTrue(score.bottom < bar.top)
            assertTrue(name.left > bar.left)
            assertEquals(score.right, bar.right, 1f)
            bar
        }
        bars.drop(1).forEach { assertEquals(bars.first().left, it.left, 1f); assertEquals(bars.first().right, it.right, 1f) }
        val colors = board.rankings.map { entry ->
            val image = compose.onNodeWithTag("benchmark-bar:${entry.modelId}", useUnmergedTree = true).captureToImage().toPixelMap()
            image[image.width / 10, image.height / 2]
        }
        assertNotEquals(colors[0], colors[1])
        assertNotEquals(colors[1], colors[2])
    }

    @Test fun referenceModelNamesStayOnOneLineAndPointsAreCompactWithoutChangingSpokenUnit() {
        val names = listOf("Gemini 4 Carbon", "Claude Opus 5.5", "GPT-6 Astra (Fast)")
        val reference = board.copy(name = "Artificial Analysis Intelligence Index", unit = "points",
            rankings = board.rankings.mapIndexed { index, entry -> entry.copy(modelName = names[index], score = listOf(60.0, 59.1, 57.0)[index]) })
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            Box(Modifier.width(400.dp)) { BenchmarkCard(reference, {}) }
        } }
        reference.rankings.forEach { entry ->
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithTag("benchmark-name:${entry.scoreId}", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(1, layouts.single().lineCount)
            assertFalse("${entry.modelName}: size=${layouts.single().size}, paragraphWidth=${layouts.single().multiParagraph.width}, constraints=${layouts.single().layoutInput.constraints}",
                layouts.single().didOverflowWidth)
            compose.onNodeWithText("${entry.score} pts", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithContentDescription("第 ${entry.rank} 名，${entry.modelName}，分数 ${entry.score} points", useUnmergedTree = true).assertIsDisplayed()
            val name = compose.onNodeWithTag("benchmark-name:${entry.scoreId}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val score = compose.onNodeWithTag("benchmark-score:${entry.scoreId}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val bar = compose.onNodeWithTag("benchmark-bar:${entry.modelId}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertEquals(name.center.y, score.center.y, 1f)
            assertTrue(name.left > bar.left)
            assertEquals(score.right, bar.right, 1f)
            assertTrue(name.bottom < bar.top)
        }
    }

    @Test fun distinctSameNamedBenchmarksUseCompactTitleSuffixWhileUniqueNamesStayPlain() {
        val other = board.copy(id = "terminal-bench-v5", benchmarkId = "terminal-bench-v5", version = "5.0")
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            BenchmarkScreen(ready.copy(boards = listOf(board, other)), {})
        } }
        compose.onNodeWithText("Terminal-Bench · 4.0.0").assertIsDisplayed()
        compose.onNodeWithText("Terminal-Bench · 5.0").assertIsDisplayed()
        compose.onNodeWithText("Terminal-Bench").assertDoesNotExist()
    }

    @Test fun compatibleTerminalBenchVersionsRenderOneCardAndOpenTheSameMergedLeaderboard() {
        val definition = BenchmarkDefinitionEntity("terminal-bench-v4", "Terminal-Bench", "4.0.0",
            "task resolution rate", compatibleVersions = listOf("4.0"), category = "coding",
            unit = "percent", higherIsBetter = true)
        fun score(id: String, model: String, value: Double, version: String) = BenchmarkRankingScoreRecord(
            BenchmarkScoreEntity(id, model, definition.id, value, metric = definition.metric,
                unit = definition.unit, higherIsBetter = true, version = version),
            BenchmarkRankingModel(model, model, "llm", null, null),
        )
        val boards = listOf(BenchmarkRankingRecord(definition, listOf(
            score("old", "deepseek/a", 66.0, "4.0"), score("new", "google/b", 72.4, "4.0.0"),
        ))).toBenchmarkBoards()
        assertEquals(1, boards.size)
        assertEquals("4.0.0", boards.single().version)
        val selected = mutableStateOf<String?>(null)
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            val id = selected.value
            if (id == null) BenchmarkScreen(BenchmarkUiState(isLoading = false, boards = boards), { selected.value = it })
            else BenchmarkLeaderboardScreen(BenchmarkUiState(isLoading = false, boards = boards), id,
                { selected.value = null })
        } }
        compose.onAllNodesWithText("Terminal-Bench", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithText("Terminal-Bench · 4.0", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("benchmark-result:old", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("benchmark-result:new", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("benchmark-card:${boards.single().id}").performClick()
        compose.runOnIdle { assertEquals(boards.single().id, selected.value) }
        compose.onNodeWithText("版本：4.0.0").assertIsDisplayed()
        compose.onNodeWithTag("benchmark-result:old").assertIsDisplayed()
        compose.onNodeWithTag("benchmark-result:new").assertIsDisplayed()
    }

    @Test fun noNumericScoresKeepTheWholeCardClickableWithoutInventingBars() {
        var opens = 0
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            BenchmarkCard(board.copy(rankings = emptyList()), onClick = { opens++ })
        } }
        compose.onNodeWithText("暂无可排名的数值成绩").assertIsDisplayed()
        compose.onNodeWithTag("benchmark-bar:deepseek/a", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("benchmark-card:${board.id}").performClick()
        assertEquals(1, opens)
    }

    @Test fun overviewAppendsEffortAndOmitsBlankEffortAndConditions() {
        val changed = board.copy(rankings = board.rankings.mapIndexed { index, entry -> entry.copy(
            reasoningEffort = listOf("Max", null, "  ")[index], variant = "thinking", harness = "Agent X",
            dataset = "public", toolsEnabled = true,
        ) })
        compose.setContent { ModelAtlasTheme(dynamicColor = false) { BenchmarkCard(changed, {}) } }
        compose.onNodeWithText("模型 A · Max", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("模型 B", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("模型 C", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("第 1 名，模型 A，分数 72.4%，推理档位：Max", useUnmergedTree = true).assertIsDisplayed()
        for (text in listOf("推理档位：Max", "thinking", "Agent X", "public", "工具：启用", "来源未提供更多执行条件")) {
            compose.onNodeWithText(text, substring = true, useUnmergedTree = true).assertDoesNotExist()
        }
    }

    @Test fun leaderboardOmitsMetricNoticesAndScaleWhileKeepingScores() {
        val state = mutableStateOf(ready)
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            BenchmarkLeaderboardScreen(state.value, board.id, {})
        } }
        for (higherIsBetter in listOf(true, false, null)) {
            compose.runOnIdle { state.value = ready.copy(boards = listOf(board.copy(higherIsBetter = higherIsBetter))) }
            compose.onNodeWithText("Terminal-Bench").assertIsDisplayed()
            compose.onNodeWithText("版本：4.0.0").assertIsDisplayed()
            compose.onNodeWithTag("benchmark-scale", useUnmergedTree = true).assertDoesNotExist()
            for (text in listOf("指标：${board.metric}", "各模型最高成绩 · 版本／配置可能不同", "仅浏览成绩，不生成最高分排名", "55%", "75%", "局部刻度 · 非零起点")) {
                compose.onNodeWithText(text, useUnmergedTree = true).assertDoesNotExist()
            }
            compose.onNodeWithTag("benchmark-bar:deepseek/a", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("72.4%", useUnmergedTree = true).assertIsDisplayed()
        }
    }

    @Test fun leaderboardShowsFullDescriptionAboveRankingInBothThemes() {
        val dark = mutableStateOf(false)
        val description = "评测简介与评分规则。".repeat(12)
        val described = board.copy(description = description)
        var pixelsPerDp = 0f
        compose.setContent { ModelAtlasTheme(darkTheme = dark.value, dynamicColor = false) {
            pixelsPerDp = LocalDensity.current.density
            Box(Modifier.width(400.dp)) {
                BenchmarkLeaderboardScreen(ready.copy(boards = listOf(described)), described.id, {})
            }
        } }
        for (isDark in listOf(false, true)) {
            compose.runOnIdle { dark.value = isDark }
            compose.onNodeWithText(description).assertIsDisplayed()
            compose.onNodeWithText("完整排行榜").assertDoesNotExist()
            compose.onNodeWithContentDescription("查看评测说明").assertDoesNotExist()
            compose.onNodeWithText("排行榜").assertIsDisplayed()
            compose.onNodeWithText("个模型", substring = true).assertDoesNotExist()
            compose.onNodeWithText(board.name).assertIsDisplayed()
            compose.onNodeWithText("版本：4.0.0").assertIsDisplayed()
            compose.onNodeWithText("编程").assertIsDisplayed()
            val intro = compose.onNodeWithTag("benchmark-introduction").fetchSemanticsNode().boundsInRoot
            assertTrue(intro.height >= 64f * pixelsPerDp - 1f)
            saveRegressionScreenshot("leaderboard-intro-${if (isDark) "dark" else "light"}")
            compose.onNodeWithTag("benchmark-bar:deepseek/a", useUnmergedTree = true).assertIsDisplayed()
        }
    }

    @Test fun fullDescriptionScrollsWithLeaderboardAndRestoresReadingPosition() {
        val described = board.copy(description = "完整说明。".repeat(200) + "说明末尾唯一标记")
        val restore = StateRestorationTester(compose)
        var backCount = 0
        restore.setContent { ModelAtlasTheme(dynamicColor = false) {
            BenchmarkLeaderboardScreen(ready.copy(boards = listOf(described)), described.id, { backCount++ })
        } }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("benchmark-description").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(described.description!!.length, layouts.single().getLineEnd(layouts.single().lineCount - 1))
        compose.onNodeWithTag("benchmark-leaderboard-list").performScrollToNode(hasTestTag("benchmark-result:a"))
        val before = compose.onNodeWithTag("benchmark-result:a").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        saveRegressionScreenshot("leaderboard-long-description-end")
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("benchmark-leaderboard").assertIsDisplayed()
        assertEquals(0, backCount)
        assertEquals(before, compose.onNodeWithTag("benchmark-result:a").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(1, backCount)
    }

    @Test fun descriptionDoesNotLeakAcrossBoardsOrIntoLoadingErrorRemovedAndBlankStates() {
        val first = board.copy(description = "只属于榜单 A 的说明")
        val second = board.copy(id = "second", name = "榜单 B", description = "只属于榜单 B 的说明")
        val state = mutableStateOf(ready.copy(boards = listOf(first, second)))
        val selected = mutableStateOf(first.id)
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            BenchmarkLeaderboardScreen(state.value, selected.value, {})
        } }
        compose.onNodeWithText(first.description!!).assertIsDisplayed()
        compose.runOnIdle { selected.value = second.id }
        compose.onNodeWithText(second.description!!).assertIsDisplayed()
        compose.onNodeWithText(first.description).assertDoesNotExist()
        for (unavailable in listOf(
            BenchmarkUiState(), BenchmarkUiState(isLoading = false, hasError = true),
            BenchmarkUiState(isLoading = false),
            ready.copy(boards = listOf(second.copy(description = " \n "))),
        )) {
            compose.runOnIdle { state.value = unavailable }
            compose.onNodeWithTag("benchmark-description").assertDoesNotExist()
            compose.onNodeWithText(second.description).assertDoesNotExist()
        }
    }

    @Test fun missingOrBlankDescriptionDoesNotOfferAnEmptyInfoAction() {
        val state = mutableStateOf(ready)
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            BenchmarkLeaderboardScreen(state.value, board.id, {})
        } }
        for (description in listOf(null, "", "  \n ")) {
            compose.runOnIdle { state.value = ready.copy(boards = listOf(board.copy(description = description))) }
            compose.onNodeWithContentDescription("查看评测说明").assertDoesNotExist()
            compose.onNodeWithTag("benchmark-description").assertDoesNotExist()
            compose.onNodeWithText("版本：4.0.0").assertIsDisplayed()
        }
    }

    @Test fun narrowDoubleFontRtlIntroductionAndLongDescriptionRemainComplete() {
        val long = board.copy(benchmarkId = "automationbench-v1.0.6", name = "A benchmark with a complete long name",
            version = "2026.11.10-preview", description = "完整说明支持窄屏、大字号与滚动。".repeat(100))
        var pixelsPerDp = 0f
        compose.setContent {
            val density = LocalDensity.current
            pixelsPerDp = density.density
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f), LocalLayoutDirection provides LayoutDirection.Rtl) {
                ModelAtlasTheme(darkTheme = true, dynamicColor = false) {
                    Box(Modifier.width(320.dp)) {
                        BenchmarkLeaderboardScreen(ready.copy(boards = listOf(long)), long.id, {})
                    }
                }
            }
        }
        val intro = compose.onNodeWithTag("benchmark-introduction").fetchSemanticsNode().boundsInRoot
        assertTrue(intro.height > 64f * pixelsPerDp)
        saveRegressionScreenshot("leaderboard-narrow-double-font-rtl")
        for (text in listOf(long.name, "版本：${long.version}", "编程")) {
            compose.onNodeWithText(text).assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertFalse(layout.didOverflowHeight)
            assertFalse("$text 横向溢出，size=${layout.size}, lines=${layout.lineCount}", layout.didOverflowWidth)
            assertEquals(text.length, layout.getLineEnd(layout.lineCount - 1))
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("benchmark-description").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow)
        assertEquals(long.description!!.length, layouts.single().getLineEnd(layouts.single().lineCount - 1))
    }

    @Test fun overviewShowsFastResultsWithoutLoadingAndSlowReadsStillShowProgress() {
        val state = mutableStateOf(BenchmarkUiState())
        compose.mainClock.autoAdvance = false
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            BenchmarkScreen(state.value, {})
        } }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("正在读取评测…").assertDoesNotExist()
        compose.runOnIdle { state.value = ready }
        compose.mainClock.advanceTimeBy(250)
        compose.onNodeWithText("正在读取评测…").assertDoesNotExist()
        compose.onNodeWithTag("benchmark-card:${board.id}").assertIsDisplayed()

        compose.runOnIdle { state.value = BenchmarkUiState() }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("正在读取评测…").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(150)
        compose.onNodeWithText("正在读取评测…").assertIsDisplayed()
    }

    @Test fun loadingErrorEmptyAndRemovedHaveDistinctRecoverableStates() {
        val state = mutableStateOf(BenchmarkUiState())
        var retries = 0
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            BenchmarkLeaderboardScreen(state.value, board.id, {}, onRetry = { retries++ })
        } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("正在读取评测…").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("正在读取评测…").assertIsDisplayed()
        compose.runOnIdle { state.value = BenchmarkUiState(isLoading = false, hasError = true) }
        compose.onNodeWithText("无法读取本地评测").assertIsDisplayed()
        compose.onNodeWithText("重试").performClick()
        assertEquals(1, retries)
        compose.runOnIdle { state.value = BenchmarkUiState(isLoading = false) }
        compose.onNodeWithText("该评测或版本已不在当前目录中。").assertIsDisplayed()
    }

    @Test fun narrowDarkRtlDoubleFontPreservesLongNamesAndScores() {
        val long = board.copy(name = "A benchmark with a complete long name", rankings = listOf(board.rankings.first().copy(
            modelName = "一个需要完整换行且不可省略的模型名称", reasoningEffort = "Max")))
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f), LocalLayoutDirection provides LayoutDirection.Rtl) {
                ModelAtlasTheme(darkTheme = true, dynamicColor = false) {
                    Box(Modifier.width(320.dp)) { BenchmarkCard(long, {}) }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(long.name, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertFalse(layout.didOverflowHeight)
        assertEquals(long.name.length, layout.getLineEnd(layout.lineCount - 1))
        assertFalse(layout.isLineEllipsized(layout.lineCount - 1))
        compose.onNodeWithContentDescription("第 1 名，一个需要完整换行且不可省略的模型名称，分数 72.4%，推理档位：Max", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("一个需要完整换行且不可省略的模型名称 · Max", useUnmergedTree = true).assertIsDisplayed()
        for (tag in listOf("benchmark-name:a", "benchmark-score:a")) {
            val values = mutableListOf<TextLayoutResult>()
            compose.onNodeWithTag(tag, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(values) }
            val result = values.single()
            assertFalse(result.didOverflowHeight)
            repeat(result.lineCount) { line ->
                assertFalse(result.isLineEllipsized(line))
                assertTrue(result.getLineRight(line) <= result.size.width + 1f)
                assertTrue(result.getLineLeft(line) >= -1f)
            }
        }
        val name = compose.onNodeWithTag("benchmark-name:a", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val score = compose.onNodeWithTag("benchmark-score:a", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val bar = compose.onNodeWithTag("benchmark-bar:deepseek/a", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(name.bottom < score.top)
        assertTrue(score.bottom < bar.top)
    }

    @Test fun narrowLeaderboardDoubleFontRtlPreservesCompleteNameEffortAndScore() {
        val entry = board.rankings.first().copy(modelName = "一个需要完整换行且不可省略的模型名称", reasoningEffort = "Max")
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f), LocalLayoutDirection provides LayoutDirection.Rtl) {
                ModelAtlasTheme(darkTheme = true, dynamicColor = false) {
                    Box(Modifier.width(320.dp)) {
                        BenchmarkResultRow(entry, board.unit, benchmarkChartRange(listOf(entry.score!!)))
                    }
                }
            }
        }
        compose.onNodeWithText("${entry.modelName} · Max", useUnmergedTree = true).assertIsDisplayed()
        for (tag in listOf("benchmark-name:a", "benchmark-score:a")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithTag(tag, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertFalse(layout.didOverflowHeight)
            assertEquals(layout.layoutInput.text.length, layout.getLineEnd(layout.lineCount - 1))
            repeat(layout.lineCount) { line ->
                assertFalse(layout.isLineEllipsized(line))
                assertTrue(layout.getLineLeft(line) >= -1f)
                assertTrue(layout.getLineRight(line) <= layout.size.width + 1f)
            }
        }
        val name = compose.onNodeWithTag("benchmark-name:a", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val score = compose.onNodeWithTag("benchmark-score:a", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val bar = compose.onNodeWithTag("benchmark-bar:${entry.modelId}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(name.bottom < score.top)
        assertTrue(score.bottom < bar.top)
    }

    @Test fun narrowLargeFontRtlNavigationLabelsRemainCompleteAndClickable() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f), LocalLayoutDirection provides LayoutDirection.Rtl) {
                ModelAtlasTheme(darkTheme = true, dynamicColor = false) {
                    Box(Modifier.width(320.dp)) {
                        ModelAtlasScaffold { padding, listState, _ ->
                            ModelListScreen(ModelListUiState(isLoading = false), bottomOverlayPadding = padding, listState = listState)
                        }
                    }
                }
            }
        }
        for ((tag, label) in listOf("nav-models" to "模型", "nav-benchmarks" to "评测", "nav-compare" to "对比", "nav-settings" to "设置")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertFalse(layout.didOverflowHeight)
            repeat(layout.lineCount) { line ->
                assertTrue(layout.getLineLeft(line) >= -1f)
                assertTrue(layout.getLineRight(line) <= layout.size.width + 1f)
                assertFalse(layout.isLineEllipsized(line))
            }
            assertEquals(label.length, layout.getLineEnd(layout.lineCount - 1))
            compose.onNodeWithTag(tag).performClick().assertIsSelected()
        }
    }

    @Test fun fullListPositionSurvivesLoadingErrorAndStateRestoration() {
        val long = board.copy(rankings = List(18) { index -> board.rankings.first().copy(
            scoreId = "score-$index", modelId = "lab/$index", modelName = "模型 $index", score = 90.0 - index, rank = index + 1,
        ) })
        val state = mutableStateOf(ready.copy(boards = listOf(long)))
        val restore = StateRestorationTester(compose)
        restore.setContent { ModelAtlasTheme(dynamicColor = false) { BenchmarkLeaderboardScreen(state.value, long.id, {}) } }
        val target = "benchmark-result:score-10"
        compose.onNodeWithTag("benchmark-leaderboard-list").performScrollToNode(hasTestTag(target))
        val before = compose.onNodeWithTag(target).fetchSemanticsNode().boundsInRoot.top
        compose.runOnIdle { state.value = BenchmarkUiState() }
        restore.emulateSavedInstanceStateRestore()
        compose.runOnIdle { state.value = ready.copy(boards = listOf(long)) }
        assertEquals(before, compose.onNodeWithTag(target).fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.runOnIdle { state.value = BenchmarkUiState(isLoading = false, hasError = true) }
        compose.runOnIdle { state.value = ready.copy(boards = listOf(long)) }
        assertEquals(before, compose.onNodeWithTag(target).fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    @Test fun fullRankingButtonAndSystemBackRestoreOverviewAndSavedDestination() {
        val restore = StateRestorationTester(compose)
        restore.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelAtlasScaffold(
                    benchmarkContent = { padding, _, onOpen -> BenchmarkScreen(ready, onOpen, bottomOverlayPadding = padding) },
                    leaderboardContent = { id, onBack, open -> BenchmarkLeaderboardScreen(ready, id, onBack, onModelClick = open) },
                ) { padding, listState, _ -> ModelListScreen(ModelListUiState(isLoading = false), bottomOverlayPadding = padding, listState = listState) }
            }
        }
        compose.onNodeWithTag("nav-benchmarks").performClick().assertIsSelected()
        compose.onNodeWithTag("benchmark-card:${board.id}").performClick()
        compose.onNodeWithTag("benchmark-leaderboard").assertIsDisplayed()
        compose.onNodeWithTag("main-pager").assertIsNotDisplayed()
        compose.onNodeWithTag("glass-navigation").assertIsNotDisplayed()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("benchmark-leaderboard").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithTag("nav-benchmarks").assertIsSelected()
        compose.onNodeWithTag("benchmark-card:${board.id}").performClick()
        pressBack()
        compose.onNodeWithTag("benchmark-screen").assertIsDisplayed()
        compose.onNodeWithTag("nav-benchmarks").assertIsSelected()
    }

    @Test fun overviewScrollRestoresAfterLeaderboardAndTabSwitch() {
        val boards = List(12) { board.copy(id = "board-$it", name = "评测 $it") }
        val state = ready.copy(boards = boards)
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            ModelAtlasScaffold(touchExplorationEnabled = true,
                benchmarkContent = { padding, _, onOpen -> BenchmarkScreen(state, onOpen, bottomOverlayPadding = padding) },
                leaderboardContent = { id, onBack, open -> BenchmarkLeaderboardScreen(state, id, onBack, onModelClick = open) },
            ) { padding, listState, _ -> ModelListScreen(ModelListUiState(isLoading = false), bottomOverlayPadding = padding, listState = listState) }
        } }
        compose.onNodeWithTag("nav-benchmarks").performClick()
        compose.onNodeWithTag("benchmark-list").performScrollToIndex(6)
        val tag = "benchmark-card:board-5"
        val before = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top
        compose.onNodeWithTag(tag).performClick()
        pressBack()
        assertEquals(before, compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.onNodeWithTag("nav-settings").performClick()
        compose.onNodeWithTag("nav-benchmarks").performClick()
        assertEquals(before, compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top, 1f)
    }
}
