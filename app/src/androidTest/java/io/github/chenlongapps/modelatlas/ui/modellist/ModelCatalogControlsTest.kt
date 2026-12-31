package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.pressBack
import io.github.chenlongapps.modelatlas.data.model.AppearanceSettings
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.model.ThemeColorSource
import io.github.chenlongapps.modelatlas.data.model.ThemeMode
import io.github.chenlongapps.modelatlas.testing.realAtlasModalityFixture
import io.github.chenlongapps.modelatlas.ui.ModelAtlasScaffold
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ModelCatalogControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun actualAtlasFiltersOfferOneCategoryPerFamilyAndRestoreMimeSelections() {
        val fixture = realAtlasModalityFixture()
        val query = restoreModelListQuery("""{"inputModalities":["image/png","image/jpeg"]}""")
        val state = mutableStateOf(ModelListUiState(listOf(fixture.summary), isLoading = false, query = query))
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            ModelListScreen(state.value, onQueryChange = { state.value = state.value.copy(query = it) })
        } }
        compose.onNodeWithTag("model-filter").performClick()
        listOf("text", "image", "audio", "video", "pdf").forEach {
            compose.onAllNodes(hasTestTag("filter-input:$it")).assertCountEquals(1)
            compose.onNodeWithTag("filter-input:$it").performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("filter-input:image").performScrollTo().assertIsSelected()
        fixture.rawInputs.filter { '/' in it }.forEach { compose.onNodeWithTag("filter-input:$it").assertDoesNotExist() }
        compose.onNodeWithTag("filter-input:pdf").performScrollTo().performClick()
        compose.onNodeWithTag("filter-result-count").assertTextContains("预览匹配 1 / 1 个模型")
        compose.onNodeWithTag("filter-apply").performClick()
        compose.onNodeWithTag("active-filter:input:image").assertExists()
        compose.onNodeWithTag("active-filter:input:pdf").assertExists()
        compose.runOnIdle { assertEquals(setOf("image", "pdf"), state.value.query.inputModalities) }
    }
    private val models = listOf(
        ModelSummary(
            "alpha/vision", "Atlas Vision", openWeights = true,
            inputModalities = listOf("text", "image", "custom"), outputModalities = listOf("text"),
            contextLimitTokens = 128_000, outputLimitTokens = 32_000,
        ),
        ModelSummary(
            "beta/chat", "Atlas Chat", openWeights = false,
            inputModalities = listOf("text"), outputModalities = listOf("text", "image"),
        ),
        ModelSummary("unknown/model", "Unknown Model"),
    )

    @Test fun compactHeaderPlacesFilterBesideSearchAndBringsModelsUp() {
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(
                    ModelListUiState(models, isLoading = false),
                    modifier = Modifier.width(360.dp),
                    windowInsets = WindowInsets(0),
                )
            }
        }
        val header = compose.onNodeWithTag("catalog-header").getUnclippedBoundsInRoot()
        val search = compose.onNodeWithTag("model-search").getUnclippedBoundsInRoot()
        val filter = compose.onNodeWithTag("model-filter")
            .assertContentDescriptionEquals("筛选模型")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
            .getUnclippedBoundsInRoot()
        val firstCard = compose.onNodeWithTag("model:alpha/vision").getUnclippedBoundsInRoot()

        assertEquals(Spacing.CardGap.value, (search.top - header.bottom).value, 1f)
        assertEquals(8f, (filter.left - search.right).value, 1f)
        assertEquals(((search.top + search.bottom) / 2).value, ((filter.top + filter.bottom) / 2).value, 1f)
        assertEquals(56f, (filter.right - filter.left).value, 1f)
        assertEquals(56f, (filter.bottom - filter.top).value, 1f)
        assertEquals(Spacing.CardGap.value, (firstCard.top - search.bottom).value, 1f)
    }

    @Test fun narrowRtlLargeFontKeepsSearchClearAndFilterIndependentlyUsable() {
        val initial = ModelListQuery(search = "atlas", weights = WeightFilter.OPEN)
        val state = mutableStateOf(ModelListUiState(models, isLoading = false, query = initial))
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                ModelAtlasTheme(darkTheme = true, dynamicColor = false) {
                    ModelListScreen(
                        state.value,
                        modifier = Modifier.width(320.dp),
                        windowInsets = WindowInsets(0),
                        onQueryChange = { state.value = state.value.copy(query = it) },
                    )
                }
            }
        }
        val search = compose.onNodeWithTag("model-search").assertIsDisplayed().getUnclippedBoundsInRoot()
        val filter = compose.onNodeWithTag("model-filter").assertIsDisplayed()
            .assertContentDescriptionEquals("筛选模型")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已应用 1 个筛选条件"))
        val filterBounds = filter.getUnclippedBoundsInRoot()
        assertEquals(8f, (search.left - filterBounds.right).value, 1f)
        assertEquals(
            ((search.top + search.bottom) / 2).value,
            ((filterBounds.top + filterBounds.bottom) / 2).value,
            1f,
        )

        compose.onNodeWithContentDescription("清空搜索").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(initial.copy(search = ""), state.value.query) }
        filter.performClick()
        compose.onNodeWithTag("model-filter-sheet").assertIsDisplayed()
    }

    @Test fun filterButtonReflectsAppliedStateInEachTheme() {
        val light = AppearanceSettings(mode = ThemeMode.Light)
        val dark = AppearanceSettings(mode = ThemeMode.Dark)
        val custom = light.copy(colorSource = ThemeColorSource.Custom, customHue = 180f)
        val appearance = mutableStateOf(light)
        val dynamic = mutableStateOf(false)
        val query = mutableStateOf(ModelListQuery())
        var expectedFill = Color.Unspecified
        compose.setContent {
            ModelAtlasTheme(appearance = appearance.value, dynamicColor = dynamic.value) {
                val colors = MaterialTheme.colorScheme
                val fill = if (query.value.filterCount > 0) colors.primaryContainer else colors.surfaceContainerLow
                SideEffect { expectedFill = fill }
                ModelListScreen(
                    ModelListUiState(models, isLoading = false, query = query.value),
                    windowInsets = WindowInsets(0),
                )
            }
        }
        for ((theme, dynamicColor) in listOf(light to false, dark to false, light to true, custom to false)) {
            for (weights in listOf(WeightFilter.ALL, WeightFilter.OPEN)) {
                compose.runOnIdle {
                    appearance.value = theme
                    dynamic.value = dynamicColor
                    query.value = ModelListQuery(weights = weights)
                }
                val pixels = compose.onNodeWithTag("model-filter").captureToImage().toPixelMap()
                val fill = pixels[pixels.width / 2, pixels.height / 5].toArgb()
                compose.runOnIdle { assertEquals(expectedFill.toArgb(), fill) }
            }
        }
    }

    @Test fun searchUpdatesCountAndClearSearchKeepsFilters() {
        val state = mutableStateOf(ModelListUiState(models, isLoading = false, query = ModelListQuery(weights = WeightFilter.OPEN)))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(state.value, onQueryChange = { state.value = state.value.copy(query = it) })
            }
        }
        compose.onNodeWithTag("model-search").performTextReplacement("beta")
        compose.onNodeWithTag("model-search").performImeAction()
        compose.onNodeWithText("匹配 0 / 3 个模型").assertIsDisplayed()
        compose.onNodeWithText("没有匹配的模型").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("model-list").performScrollToNode(hasTestTag("catalog-query"))
        compose.onNodeWithContentDescription("清空搜索").performClick()
        compose.onNodeWithTag("model-filter").assertIsDisplayed()
        compose.onNodeWithText("匹配 1 / 3 个模型").assertIsDisplayed()
        compose.onNodeWithTag("model-list").performScrollToNode(hasTestTag("model:alpha/vision"))
        compose.onNodeWithText("Atlas Vision").assertIsDisplayed()
        compose.onNodeWithText("Atlas Chat").assertDoesNotExist()
        compose.runOnIdle { assertEquals(WeightFilter.OPEN, state.value.query.weights) }
    }

    @Test fun noResultsResetClearsSearchAndFiltersButEmptyCatalogKeepsOwnState() {
        val state = mutableStateOf(ModelListUiState(models, isLoading = false, query = ModelListQuery(search = "missing", labs = setOf("alpha"))))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(state.value, onQueryChange = { state.value = state.value.copy(query = it) })
            }
        }
        compose.onNodeWithText("目录暂时为空").assertDoesNotExist()
        compose.onNodeWithText("清除全部条件").performScrollTo().performClick()
        compose.onNodeWithText("模型目录 · 3 个模型").assertDoesNotExist()
        compose.onNodeWithText("匹配 0 / 3 个模型").assertDoesNotExist()
        compose.onNodeWithTag("model-filter").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(models = emptyList()) }
        compose.onNodeWithText("目录暂时为空").assertIsDisplayed()
        compose.onNodeWithText("没有匹配的模型").assertDoesNotExist()
    }

    @Test fun sheetCombinesDirectionalFiltersAndResetKeepsSearch() {
        val state = mutableStateOf(ModelListUiState(models, isLoading = false, query = ModelListQuery(search = "atlas")))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(state.value, onQueryChange = { state.value = state.value.copy(query = it) })
            }
        }
        compose.onNodeWithTag("model-filter").performClick()
        compose.onNodeWithTag("filter-lab:alpha").performScrollTo().performClick()
        compose.onNodeWithTag("filter-lab:beta").performScrollTo().performClick()
        compose.onNodeWithTag("filter-result-count").assertTextContains("预览匹配 2 / 3 个模型")
        compose.onNodeWithTag("filter-input:image").performScrollTo().performClick()
        compose.onNodeWithTag("filter-result-count").assertTextContains("预览匹配 1 / 3 个模型")
        compose.onNodeWithTag("filter-output:image").performScrollTo().performClick()
        compose.onNodeWithTag("filter-result-count").assertTextContains("预览匹配 0 / 3 个模型")
        compose.onNodeWithTag("filter-input:custom").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(ModelListQuery(search = "atlas"), state.value.query) }
        compose.onNodeWithTag("filter-reset").performClick()
        compose.onNodeWithTag("filter-result-count").assertTextContains("预览匹配 2 / 3 个模型")
        compose.onNodeWithTag("filter-apply").performClick()
        compose.onNodeWithTag("model-search").assertTextContains("atlas")
        compose.runOnIdle { assertEquals(ModelListQuery(search = "atlas"), state.value.query) }
    }

    @Test fun narrowDarkLargeFontSheetKeepsFooterAndSelectedOptionsAccessibleAfterRefresh() {
        val state = mutableStateOf(ModelListUiState(models, isLoading = false))
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                ModelAtlasTheme(darkTheme = true, dynamicColor = false) {
                    ModelListScreen(
                        state.value, modifier = Modifier.width(320.dp), windowInsets = WindowInsets(0),
                        onQueryChange = { state.value = state.value.copy(query = it) },
                    )
                }
            }
        }
        compose.onNodeWithTag("model-filter").performClick()
        compose.onNodeWithTag("filter-lab:alpha").performScrollTo().performClick()
        // 目录变化不会自动丢弃正在使用的条件，消失的选项仍可取消。
        compose.runOnIdle { state.value = state.value.copy(models = models.drop(1)) }
        compose.onNodeWithTag("filter-lab:alpha").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("filter-weights:OPEN").performScrollTo().performClick()
        compose.onNodeWithTag("filter-output:image").performScrollTo().performClick()
        compose.onNodeWithText("上下文长度至少").assertDoesNotExist()
        compose.onNodeWithText("最大输出至少").assertDoesNotExist()
        compose.onNodeWithText("列表报价").assertDoesNotExist()
        compose.onNodeWithTag("filter-reset").assertIsDisplayed().performClick()
        compose.onNodeWithTag("filter-apply").assertIsDisplayed().performClick()
        compose.onNodeWithTag("model-filter").assertIsDisplayed()
    }

    @Test fun tabSwitchAndUiRestorationKeepQueryAndSheetSelection() {
        val state = mutableStateOf(ModelListUiState(models, isLoading = false))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelAtlasScaffold { padding, listState, _ ->
                    ModelListScreen(
                        state.value, bottomOverlayPadding = padding, listState = listState,
                        onQueryChange = { state.value = state.value.copy(query = it) },
                    )
                }
            }
        }
        compose.onNodeWithTag("model-search").performTextReplacement("atlas")
        compose.onNodeWithTag("model-search").performImeAction()
        compose.onNodeWithTag("nav-settings").performClick()
        compose.onNodeWithTag("nav-models").performClick()
        compose.onNodeWithTag("model-search").assertTextContains("atlas")
        compose.onNodeWithTag("model-filter").performClick()
        compose.onNodeWithTag("filter-weights:UNKNOWN").performScrollTo().performClick().assertIsSelected()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("filter-weights:UNKNOWN").performScrollTo().assertIsSelected()
        compose.runOnIdle { assertEquals(WeightFilter.ALL, state.value.query.weights) }
        compose.onNodeWithTag("filter-apply").performClick()
        compose.onNodeWithText("匹配 0 / 3 个模型").assertIsDisplayed()
    }

    @Test fun systemBackDiscardsDraftAndOnlyApplyCommits() {
        val initial = ModelListQuery(search = "atlas", weights = WeightFilter.OPEN)
        val state = mutableStateOf(ModelListUiState(models, isLoading = false, query = initial))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(state.value, onQueryChange = { state.value = state.value.copy(query = it) })
            }
        }
        compose.onNodeWithTag("model-filter").performClick()
        compose.onNodeWithTag("filter-weights:CLOSED").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(initial, state.value.query) }
        compose.onNodeWithContentDescription("关闭筛选，放弃未应用的修改").assertDoesNotExist()
        pressBack()
        compose.onNodeWithTag("model-filter").performClick()
        compose.onNodeWithTag("filter-weights:OPEN").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("filter-reset").performClick()
        pressBack()
        compose.runOnIdle { assertEquals(initial, state.value.query) }
        compose.onNodeWithTag("model-filter").performClick()
        compose.onNodeWithTag("filter-weights:OPEN").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("filter-weights:CLOSED").performScrollTo().performClick()
        compose.onNodeWithTag("filter-apply").assertTextContains("应用").performClick()
        compose.runOnIdle { assertEquals(initial.copy(weights = WeightFilter.CLOSED), state.value.query) }
        compose.onNodeWithTag("active-filter:weights").assertIsDisplayed()
    }

    @Test fun systemBackInScaffoldClosesTheSheetBeforeAnyPageNavigation() {
        val initial = ModelListQuery(weights = WeightFilter.OPEN)
        val state = mutableStateOf(ModelListUiState(models, isLoading = false, query = initial))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelAtlasScaffold { padding, listState, open ->
                    ModelListScreen(state.value, bottomOverlayPadding = padding, listState = listState,
                        onModelClick = open, onQueryChange = { state.value = state.value.copy(query = it) })
                }
            }
        }
        compose.onNodeWithTag("model-filter").performClick()
        compose.onNodeWithTag("filter-weights:CLOSED").performScrollTo().performClick()
        pressBack()
        compose.onNodeWithTag("filter-apply").assertDoesNotExist()
        compose.onNodeWithTag("model-search").assertIsDisplayed()
        compose.onNodeWithTag("model-detail-screen").assertDoesNotExist()
        compose.runOnIdle { assertEquals(initial, state.value.query) }
    }

    @Test fun removableConditionsAndResetNeverClearSearchOrUnrelatedConditions() {
        val initial = ModelListQuery(
            search = "atlas", labs = setOf("alpha"), weights = WeightFilter.OPEN,
            inputModalities = setOf("image"),
        )
        val state = mutableStateOf(ModelListUiState(models, isLoading = false, query = initial))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(state.value, onQueryChange = { state.value = state.value.copy(query = it) })
            }
        }
        compose.onNodeWithTag("active-filter:input:image").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(initial.copy(inputModalities = emptySet()), state.value.query) }
        compose.onNodeWithTag("active-filter:lab:alpha").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(initial.copy(inputModalities = emptySet(), labs = emptySet()), state.value.query) }
        compose.onNodeWithTag("reset-filters").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(ModelListQuery(search = "atlas"), state.value.query) }
        compose.onNodeWithTag("model-search").assertTextContains("atlas")
        compose.onNodeWithTag("active-filter:weights").assertDoesNotExist()
    }

    @Test fun labBrandNamesKeepRawIdsInSelectionsAndRemovableTags() {
        val catalog = listOf(
            ModelSummary("openai/one", "One", labDisplayName = "OpenAI"),
            ModelSummary("deepseek/two", "Two", labDisplayName = "DeepSeek"),
        )
        val state = mutableStateOf(ModelListUiState(catalog, isLoading = false))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(state.value, onQueryChange = { state.value = state.value.copy(query = it) })
            }
        }
        compose.onNodeWithTag("model-filter").performClick()
        compose.onNodeWithText("研发机构").assertIsDisplayed()
        compose.onNodeWithTag("filter-lab:openai").performScrollTo().assertTextContains("OpenAI").performClick()
        compose.onNodeWithTag("filter-lab:deepseek").assertTextContains("DeepSeek")
        compose.onNodeWithTag("filter-result-count").assertTextContains("预览匹配 1 / 2 个模型")
        compose.onNodeWithTag("filter-apply").performClick()
        compose.runOnIdle { assertEquals(setOf("openai"), state.value.query.labs) }
        compose.onNodeWithTag("active-filter:lab:openai").assertTextContains("研发机构：OpenAI")
        compose.runOnIdle {
            state.value = state.value.copy(models = listOf(catalog.first().copy(labDisplayName = "New Brand"), catalog.last()))
        }
        compose.onNodeWithTag("active-filter:lab:openai").assertTextContains("研发机构：New Brand")
        compose.onNodeWithContentDescription("移除筛选：研发机构：New Brand").performClick()
        compose.runOnIdle { assertEquals(emptySet<String>(), state.value.query.labs) }
    }

    @Test fun collapsedLabsPreferWellKnownLabsOverAlphabeticalOrder() {
        val popularLabs = listOf("openai", "anthropic", "google", "deepseek", "alibaba", "meta", "xai", "moonshotai")
        val catalog = (popularLabs + listOf("ai21", "aaa", "mistral")).sorted().map {
            ModelSummary("$it/model", it)
        }
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(ModelListUiState(catalog, isLoading = false))
            }
        }
        compose.onNodeWithTag("model-filter").performClick()
        popularLabs.forEach { compose.onNodeWithTag("filter-lab:$it").assertExists() }
        compose.onNodeWithTag("filter-lab:ai21").assertDoesNotExist()
        compose.onNodeWithTag("filter-lab:aaa").assertDoesNotExist()
        compose.onNodeWithTag("filter-lab:mistral").assertDoesNotExist()
        compose.onNodeWithTag("filter-labs-more").performScrollTo().performClick()
        compose.onNodeWithTag("filter-lab:ai21").assertExists()
        compose.onNodeWithTag("filter-lab:aaa").assertExists()
        compose.onNodeWithTag("filter-lab:mistral").assertExists()
    }

    @Test fun otherLabsUseFullCatalogCountsEvenWhenSearchMatchesNothing() {
        val counts = linkedMapOf("zzz" to 9, "yyy" to 8, "xxx" to 7, "www" to 6, "vvv" to 5, "uuu" to 4, "ttt" to 3, "aaa" to 2)
        val catalog = listOf(ModelSummary("openai/one", "One")) + counts.flatMap { (lab, count) ->
            List(count) { ModelSummary("$lab/$it", "$lab $it") }
        }
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelFilterSheet(
                    models = catalog, query = ModelListQuery(search = "no-match"),
                    onQueryChange = {}, onDismiss = {},
                )
            }
        }
        compose.onNodeWithTag("filter-result-count").assertTextContains("预览匹配 0 / ${catalog.size} 个模型")
        compose.onNodeWithTag("filter-lab:openai").assertExists()
        counts.keys.take(7).forEach { compose.onNodeWithTag("filter-lab:$it").assertExists() }
        compose.onNodeWithTag("filter-lab:aaa").assertDoesNotExist()
        compose.onNodeWithTag("filter-labs-more").performScrollTo().performClick()
        compose.onNodeWithTag("filter-lab:aaa").assertExists()
    }

    @Test fun moreLabsCanExpandAndCollapseWithoutHidingSelectedLab() {
        val catalog = List(12) { ModelSummary("lab${it.toString().padStart(2, '0')}/model", "模型 $it") }
        val state = mutableStateOf(ModelListUiState(catalog, isLoading = false))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(state.value, onQueryChange = { state.value = state.value.copy(query = it) })
            }
        }
        compose.onNodeWithTag("model-filter").performClick()
        compose.onNodeWithTag("filter-lab:lab11").assertDoesNotExist()
        compose.onNodeWithTag("filter-labs-more").performScrollTo().performClick()
        compose.onNodeWithTag("filter-lab:lab11").performScrollTo().performClick()
        compose.onNodeWithTag("filter-labs-more").performScrollTo().performClick()
        compose.onNodeWithTag("filter-lab:lab11").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("filter-apply").performClick()
        compose.runOnIdle { assertEquals(setOf("lab11"), state.value.query.labs) }
        compose.onNodeWithTag("active-filter:lab:lab11").assertIsDisplayed()
    }
}
