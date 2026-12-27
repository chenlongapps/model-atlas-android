package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.data.model.ModelPriceSummary
import io.github.chenlongapps.modelatlas.data.model.ModelPriceTierSummary
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import io.github.chenlongapps.modelatlas.ui.ModelAtlasScaffold
import io.github.chenlongapps.modelatlas.ui.modeldetail.ModelDetailScreen
import io.github.chenlongapps.modelatlas.ui.modeldetail.ModelDetailStatus
import io.github.chenlongapps.modelatlas.ui.modeldetail.ModelDetailUiState
import io.github.chenlongapps.modelatlas.ui.settings.DataSourceRoute
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

class CatalogAutoRefreshTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var repository: Repository
    private lateinit var viewModel: ModelListViewModel

    @Test fun slowSyncAndUpdateStayInTheTitleWithoutMovingCards() {
        show()
        val first = compose.onNodeWithTag("model:lab/0")
        val before = first.getUnclippedBoundsInRoot().top
        compose.mainClock.advanceTimeBy(750)
        compose.onNodeWithContentDescription("正在同步模型目录").assertIsDisplayed()
        compose.onNode(indeterminateProgress).assertDoesNotExist()
        assertEquals(before, first.getUnclippedBoundsInRoot().top)
        finishRefresh { remote = models.value.map { it.copy(name = "Updated " + it.id) } }
        compose.onNodeWithContentDescription("模型目录已更新").assertIsDisplayed()
        compose.onNodeWithTag("catalog-notice").assertDoesNotExist()
        assertEquals(before, first.getUnclippedBoundsInRoot().top)
    }

    @Test fun automaticUpdateKeepsVisibleCardPositionAndDetailReturnSource() {
        show()
        compose.onNodeWithText("Cached 0").assertIsDisplayed()
        compose.onNode(indeterminateProgress).assertDoesNotExist()
        compose.onNodeWithTag("model-list").performScrollToNode(hasTestTag("model:lab/20"))
        val before = compose.onNodeWithTag("model:lab/20").getUnclippedBoundsInRoot().top
        finishRefresh {
            remote = remote + models.value.map { if (it.id == "lab/20") it.copy(name = "Updated 20") else it }
        }
        compose.onNodeWithText("Updated 20").assertIsDisplayed()
        assertEquals(before.value, compose.onNodeWithTag("model:lab/20").getUnclippedBoundsInRoot().top.value, 1f)
        compose.onNode(indeterminateProgress).assertDoesNotExist()
        compose.onNodeWithText("Updated 20").performClick()
        compose.onNodeWithTag("model-detail-screen").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("Updated 20").assertIsDisplayed()
        assertEquals(before.value, compose.onNodeWithTag("model:lab/20").getUnclippedBoundsInRoot().top.value, 1f)
        compose.runOnIdle { assertEquals(1, repository.requests) }
    }

    @Test fun tabSwitchActivityRecreationAndResumeDoNotRestartInFlightRefresh() {
        show()
        val query = ModelListQuery(search = "Cached", labs = setOf("lab"))
        compose.runOnIdle { viewModel.setQuery(query) }
        compose.onNodeWithTag("nav-settings").performClick()
        compose.onNodeWithText("关于").assertIsDisplayed()
        val originalViewModel = viewModel
        val scenario = compose.activityRule.scenario
        scenario.recreate()
        attachCatalog()
        assertSame(originalViewModel, viewModel)
        compose.onNodeWithText("关于").assertIsDisplayed()
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithText("关于").assertIsDisplayed()
        finishRefresh {
            remote = models.value.map { model ->
                if (model.id == "lab/0") model.copy(price = model.price?.copy(input = 3.0)) else model
            }
        }
        compose.onNodeWithText("关于").assertIsDisplayed()
        compose.onNodeWithTag("nav-models").performClick()
        compose.onNodeWithText("$3").assertIsDisplayed()
        compose.onNodeWithText("Cached 0").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(40, viewModel.uiState.value.models.size)
            assertEquals(query, viewModel.uiState.value.query)
            assertEquals(1, repository.requests)
        }
    }

    @Test fun pullDuringAutomaticRefreshSharesItAndLaterManualRefreshReportsResults() {
        show()
        compose.onNodeWithTag("model-list").performTouchInput { swipeDown() }
        compose.runOnIdle { assertEquals(1, repository.requests) }
        compose.onNode(indeterminateProgress).assertIsDisplayed()
        finishRefresh()
        compose.onNodeWithText("Latest").assertIsDisplayed()
        compose.onNodeWithText("模型目录已更新").assertIsDisplayed()
        refreshThroughAccessibility()
        compose.onNodeWithText("已是最新数据").assertIsDisplayed()
        compose.runOnIdle { repository.failure = IOException("offline") }
        refreshThroughAccessibility()
        compose.onNodeWithText("Latest").assertIsDisplayed()
        compose.onNodeWithText("无法连接模型目录，请检查网络后重试。").assertIsDisplayed()
        compose.runOnIdle { assertEquals(3, repository.requests) }
    }

    @Test fun settingsCountFollowsThePublishedSnapshotThroughoutAutomaticRefresh() {
        show()
        compose.runOnIdle { viewModel.setQuery(ModelListQuery(search = "lab/0")) }
        compose.onNodeWithText("匹配 1 / 40 个模型").assertIsDisplayed()
        openDataSource()
        compose.onNodeWithText("模型目录 · 40 个模型").assertIsDisplayed()
        finishRefresh()
        compose.onNodeWithText("模型目录 · 1 个模型").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, repository.requests) }
    }

    @Test fun unchangedAutomaticRefreshDismissesTheIndicatorWithoutANotice() {
        show()
        compose.onNode(indeterminateProgress).assertDoesNotExist()
        finishRefresh { remote = models.value }
        assertCachedWithoutRefreshFeedback()
    }

    @Test fun failedAutomaticRefreshDismissesTheIndicatorWithoutANotice() {
        show()
        compose.onNode(indeterminateProgress).assertDoesNotExist()
        finishRefresh { failure = IOException("offline") }
        assertCachedWithoutRefreshFeedback()
    }

    private fun assertCachedWithoutRefreshFeedback() {
        compose.onNodeWithText("Cached 0").assertIsDisplayed()
        compose.onNode(indeterminateProgress).assertDoesNotExist()
        compose.onNodeWithTag("catalog-notice").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, repository.requests) }
    }

    private fun openDataSource() {
        compose.onNodeWithTag("nav-settings").performClick()
        compose.onNodeWithText("关于").performClick()
        compose.onNodeWithTag("about-content").performScrollToNode(hasText("数据来源与许可"))
        compose.onNodeWithText("数据来源与许可").performClick()
    }

    private fun refreshThroughAccessibility() {
        val actions = compose.onNodeWithTag("model-list").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { check(actions.single { it.label == "刷新目录" }.action()) }
    }

    private fun finishRefresh(prepare: Repository.() -> Unit = {}) {
        compose.runOnIdle {
            repository.prepare()
            repository.gate.complete(Unit)
        }
        compose.waitUntil { viewModel.uiState.value.refreshMode == RefreshMode.IDLE }
    }

    private fun show() {
        repository = Repository()
        attachCatalog()
    }

    private fun attachCatalog() {
        val factory = viewModelFactory { initializer { ModelListViewModel(repository, createSavedStateHandle(), Dispatchers.IO) } }
        compose.activityRule.scenario.onActivity { activity ->
            val catalogViewModel = ViewModelProvider.create(activity, factory)[ModelListViewModel::class]
            viewModel = catalogViewModel
            activity.setContent {
                val state by catalogViewModel.uiState.collectAsStateWithLifecycle()
                ModelAtlasTheme(dynamicColor = false) {
                    ModelAtlasScaffold(
                        dataSourceContent = { back -> DataSourceRoute(catalogViewModel, back) },
                        detailContent = { id, back ->
                            val models by repository.models.collectAsState()
                            val model = models.firstOrNull { it.id == id }
                            ModelDetailScreen(ModelDetailUiState(id,
                                if (model == null) ModelDetailStatus.NOT_FOUND else ModelDetailStatus.CONTENT,
                                model?.let { ModelDetail(it.id, it.name, fetchedAtEpochMillis = 1) }), onBack = back)
                        },
                    ) { padding, listState, click ->
                        ModelListScreen(state, onRefresh = catalogViewModel::refresh, onDismissNotice = catalogViewModel::clearMessage,
                            bottomOverlayPadding = padding, listState = listState, onModelClick = click)
                    }
                }
            }
        }
    }

    private class Repository : ModelRepository {
        val models = MutableStateFlow(List(40) { index ->
            ModelSummary("lab/$index", "Cached $index", price = if (index == 0) ModelPriceSummary(
                "p", "Provider", false, input = 1.0,
                tiers = listOf(ModelPriceTierSummary("context", 272_000, input = 2.0)),
            ) else null)
        })
        var remote = listOf(ModelSummary("lab/latest", "Latest"))
        val gate = CompletableDeferred<Unit>()
        var requests = 0
        var failure: Exception? = null
        override fun observeModels() = models
        override fun observeModelDetail(id: String, reconcileBenchmarks: Boolean) = models.map { rows ->
            rows.firstOrNull { it.id == id }?.let { ModelDetail(it.id, it.name, fetchedAtEpochMillis = 1) }
        }
        override suspend fun hasLocalCatalog() = true
        override suspend fun refresh(): Boolean {
            requests++
            gate.await()
            failure?.let { throw it }
            val changed = models.value != remote
            models.value = remote
            return changed
        }
    }

    private val indeterminateProgress = SemanticsMatcher.expectValue(
        SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate,
    )
}
