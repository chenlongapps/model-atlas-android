package io.github.chenlongapps.modelatlas.ui.chat

import android.os.ParcelFileDescriptor
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import io.github.chenlongapps.modelatlas.ai.history.ChatScrollPosition
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.data.model.AppearanceSettings
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.model.ThemeColorSource
import io.github.chenlongapps.modelatlas.ui.ModelAtlasScaffold
import io.github.chenlongapps.modelatlas.ui.favorites.FavoriteActionState
import io.github.chenlongapps.modelatlas.ui.model.ModelIdentityRole
import io.github.chenlongapps.modelatlas.ui.modeldetail.ModelBackTestInput
import io.github.chenlongapps.modelatlas.ui.modeldetail.ModelDetailScreen
import io.github.chenlongapps.modelatlas.ui.modeldetail.ModelDetailStatus
import io.github.chenlongapps.modelatlas.ui.modeldetail.ModelDetailUiState
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

private val model = ModelSummary("openai/one", "模型 One", openWeights = true, license = "MIT")
private val modelMetadata = ModelDetailMetadata(openWeights = true)
private val modelList = AssistantDataComponent.ModelList(listOf(model))
private val modelDetails = AssistantDataComponent.ModelDetail(model.id, model.name, modelMetadata, model.license, null)
private val cardTag = "model:${model.id}"
private val detailColor = Color(0xFF00EFCA)

class AssistantModelTransitionTest {
    @get:Rule val compose = createComposeRule()
    private val back = ModelBackTestInput()
    private val turn = modelTurn(modelList)
    private val turns = listOf(turn) + List(18) { index ->
        ChatTurn((index + 2).toLong(), "后续问题 $index").also {
            it.update(ChatReply("后续回复 $index", ChatReplyStatus.COMPLETE))
        }
    }
    private lateinit var list: LazyListState
    private var disposedDetails = 0
    private var favoriteToggles = 0

    @Test fun modelListUsesTheTappedDuplicateAndReturnsAfterDetailScroll() {
        turn.update(ChatReply(listOf(data(modelList), data(modelList)), ChatReplyStatus.COMPLETE))
        show()
        val cards = compose.onAllNodesWithTag(cardTag)
        val first = cards[0].fetchSemanticsNode().boundsInRoot
        val second = cards[1].fetchSemanticsNode().boundsInRoot
        assertTrue(second.top > first.top)
        compose.mainClock.autoAdvance = false
        cards[1].performClick()
        compose.mainClock.advanceTimeBy(176)
        assertBetweenSourceAndScreen(second, detailBounds())
        compose.onNodeWithTag("chat-screen").assertDoesNotExist()
        compose.onNodeWithTag("chat-input").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(560)
        compose.onNodeWithTag("model-detail-scroll").performScrollToIndex(2)
        compose.mainClock.advanceTimeBy(64)
        val favorite = compose.onNodeWithTag("detail-favorite").assertIsEnabled().fetchSemanticsNode().boundsInRoot.center
        pressBack()
        compose.mainClock.advanceTimeBy(80)
        assertBetweenSourceAndScreen(second, detailBounds())
        compose.onNodeWithTag("model-detail-screen").assertDoesNotExist()
        compose.onNodeWithTag("chat-screen").assertDoesNotExist()
        compose.onRoot().performTouchInput { click(favorite) }
        compose.runOnIdle {
            assertEquals(0, favoriteToggles)
            assertEquals(0, disposedDetails)
        }
        finishReturn()
        assertEquals(second, cards[1].fetchSemanticsNode().boundsInRoot)
    }

    @Test fun modelDetailCardSupportsPredictivePauseCancelAndCommit() {
        turn.update(ChatReply(listOf(data(modelDetails)), ChatReplyStatus.COMPLETE))
        show()
        val source = compose.onNodeWithTag(cardTag).fetchSemanticsNode().boundsInRoot
        assertSharedIdentity(cardTag)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(cardTag).performClick()
        compose.mainClock.advanceTimeBy(176)
        assertBetweenSourceAndScreen(source, detailBounds())
        compose.mainClock.advanceTimeBy(560)
        val expanded = detailBounds()
        assertSharedIdentity("model-detail-hero")
        compose.runOnIdle { back.start(); back.progress(.12f) }
        compose.mainClock.advanceTimeBy(96)
        val paused = detailBounds()
        assertBetweenSourceAndScreen(source, paused)
        compose.mainClock.advanceTimeBy(300)
        assertEquals(paused, detailBounds())
        compose.runOnIdle { back.cancel() }
        compose.mainClock.advanceTimeBy(560)
        assertEquals(expanded, detailBounds())
        compose.onNodeWithTag("model-detail-hero").assertIsDisplayed()
        compose.runOnIdle { back.start(); back.progress(.45f) }
        compose.mainClock.advanceTimeBy(64)
        compose.runOnIdle { back.complete() }
        finishReturn()
        assertEquals(source, compose.onNodeWithTag(cardTag).fetchSemanticsNode().boundsInRoot)
    }

    @Test fun removedSourceFadesAcrossTheViewport() {
        show()
        compose.onNodeWithTag(cardTag).performClick()
        compose.onNodeWithTag("model-detail-hero").assertIsDisplayed()
        compose.runOnIdle { turn.update(ChatReply("卡片已移除", ChatReplyStatus.COMPLETE)) }
        assertFallbackReturn()
        compose.onNodeWithTag(cardTag).assertDoesNotExist()
    }

    @Test fun offscreenCardInTheSameTurnFadesAndRestoresTheSavedPosition() {
        turn.update(ChatReply(listOf(data(modelList), ChatContentBlock.Markdown(
            (1..60).joinToString("\n\n") { "回复段落 $it" },
        )), ChatReplyStatus.COMPLETE))
        show()
        val card = compose.onNodeWithTag(cardTag)
        val source = card.fetchSemanticsNode().boundsInRoot
        card.performClick()
        compose.onNodeWithTag("model-detail-hero").assertIsDisplayed()
        compose.runOnIdle { list.requestScrollToItem(0, source.bottom.toInt() + 100) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(0, list.firstVisibleItemIndex)
            assertTrue(list.firstVisibleItemScrollOffset > source.bottom)
        }
        assertFallbackReturn()
        assertEquals(source, card.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun recreatedRouteUsesCanonicalIdAndFadesBack() {
        val restoration = StateRestorationTester(compose)
        show(restoration, loading = true)
        val card = compose.onNodeWithTag(cardTag)
        card.performClick()
        compose.onNodeWithTag("model-detail-hero").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("model-detail-hero").assertDoesNotExist()
        compose.onNodeWithTag("model-container:${model.id}:detail").assertIsDisplayed()
        assertFallbackReturn()
        card.assertIsDisplayed()
    }

    @Test fun returningDuringEntrySettlesBeforeTheNextOpen() {
        show()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(cardTag).performClick()
        compose.mainClock.advanceTimeBy(80)
        compose.onNodeWithContentDescription("返回").performClick()
        finishReturn()
        compose.onNodeWithTag(cardTag).performClick()
        compose.onNodeWithTag("model-detail-hero").assertIsDisplayed()
    }

    @Test fun systemEdgeSwipeReturnsFromDetailToChat() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val gestureNavigation = Settings.Secure.getInt(instrumentation.targetContext.contentResolver, "navigation_mode", -1) == 2
        assumeTrue(gestureNavigation)
        show()
        compose.onNodeWithTag(cardTag).performClick()
        compose.onNodeWithTag("model-detail-hero").assertIsDisplayed()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val y = root.center.y.toInt()
        val endX = (root.width * .65f).toInt()
        val swipe = instrumentation.uiAutomation.executeShellCommand("input touchscreen swipe 1 $y $endX $y 420")
        ParcelFileDescriptor.AutoCloseInputStream(swipe).use { it.readBytes() }
        compose.onNodeWithTag("chat-screen").assertIsDisplayed()
        compose.onNodeWithTag(cardTag).assertIsDisplayed()
    }

    @Test fun narrowLargeFontRtlKeepsTheIdentityAndReturnReachableWithACustomTheme() {
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(
                LocalDensity provides Density(density, fontScale = 2f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                AssistantModelTestContent(
                    listOf(modelTurn(modelDetails)), modifier = Modifier.width(320.dp),
                    appearance = AppearanceSettings(colorSource = ThemeColorSource.Custom, customHue = 24f),
                )
            }
        }
        compose.onNodeWithTag("nav-chat").performClick()
        compose.onNodeWithTag(cardTag).performClick()
        assertSharedIdentity("model-detail-hero")
        compose.onNodeWithContentDescription("返回").assertIsDisplayed().performClick()
        compose.onNodeWithTag(cardTag).assertIsDisplayed()
    }

    private fun assertSharedIdentity(parent: String) {
        for (role in ModelIdentityRole.entries) {
            val tag = "model-shared:${model.id}:$role"
            compose.onNode(hasTestTag(tag) and hasAnyAncestor(hasTestTag(parent)), useUnmergedTree = true)
                .assertIsDisplayed()
        }
    }

    private fun show(restoration: StateRestorationTester? = null, loading: Boolean = false) {
        val content: @Composable () -> Unit = {
            val dispatcher = LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
            DisposableEffect(dispatcher) {
                dispatcher.addInput(back)
                onDispose { dispatcher.removeInput(back) }
            }
            AssistantModelTestContent(
                turns,
                onList = { list = it },
                loading = loading,
                onDisposeDetail = { disposedDetails++ },
                onToggleFavorite = { favoriteToggles++ },
            )
        }
        if (restoration == null) compose.setContent(content) else restoration.setContent(content)
        compose.onNodeWithTag("nav-chat").performClick()
        compose.onAllNodesWithTag(cardTag)[0].assertIsDisplayed()
    }

    private fun assertFallbackReturn() {
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("返回").performClick()
        compose.mainClock.advanceTimeBy(80)
        assertEquals(root, detailBounds())
        finishReturn()
    }

    private fun finishReturn() {
        compose.mainClock.advanceTimeBy(640)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("chat-screen").assertIsDisplayed()
        compose.onNodeWithTag("model-detail-screen").assertDoesNotExist()
        assertNull(detailBounds())
    }

    private fun assertBetweenSourceAndScreen(source: Rect, middle: Rect?) {
        requireNotNull(middle) { "未检测到详情容器中间帧" }
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val progress = (middle.height - source.height) / (screen.height - source.height)
        assertTrue("预期整卡中间帧：$source → $middle → $screen", progress in 0.02f..0.98f)
        val expected = lerp(source, screen, progress)
        assertEquals(expected.top, middle.top, 8f)
        assertEquals(expected.left, middle.left, 5f)
    }

    private fun detailBounds(): Rect? {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        var left = pixels.width
        var top = pixels.height
        var right = -1
        var bottom = -1
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val color = pixels[x, y]
            if (color.green > color.red + .06f && color.blue > color.red + .06f) {
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x)
                bottom = maxOf(bottom, y)
            }
        }
        return if (right < 0) null else Rect(left.toFloat(), top.toFloat(), right + 1f, bottom + 1f)
    }
}

class AssistantModelReducedMotionTest {
    @get:Rule val compose = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor = 0f
    })

    @Test fun modelDetailEntersAndReturnsWithoutAnAnimatedInterval() {
        compose.setContent { AssistantModelTestContent(listOf(modelTurn(modelDetails))) }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("nav-chat").performClick()
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithTag(cardTag).performClick()
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithTag("model-detail-hero").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithTag(cardTag).assertIsDisplayed()
        compose.onNodeWithTag("model-detail-screen").assertDoesNotExist()
    }
}

@Composable
private fun AssistantModelTestContent(
    turns: List<ChatTurn>,
    modifier: Modifier = Modifier,
    appearance: AppearanceSettings? = null,
    onList: (LazyListState) -> Unit = {},
    loading: Boolean = false,
    onDisposeDetail: () -> Unit = {},
    onToggleFavorite: () -> Unit = {},
) {
    ModelAtlasTheme(darkTheme = true, dynamicColor = false, appearance = appearance) {
        ModelAtlasScaffold(
            modifier = modifier,
            chatContent = { padding, visible, onBack, openModel ->
                val list = rememberLazyListState()
                onList(list)
                ChatScreen(
                    ChatUiState(turns = turns, modelId = "local-model", scroll = ChatScrollPosition(followLatest = false)),
                    bottomOverlayPadding = padding, isVisible = visible, onBack = onBack, onOpenModel = openModel, listState = list,
                )
            },
            assistantDetailContent = { id, close ->
                DisposableEffect(id) { onDispose(onDisposeDetail) }
                Box(Modifier.fillMaxSize().background(detailColor)) {
                    val state = if (loading) ModelDetailUiState(id) else ModelDetailUiState(
                        id, ModelDetailStatus.CONTENT, ModelDetail(id, model.name, metadata = modelMetadata,
                            license = model.license, fetchedAtEpochMillis = 0),
                    )
                    ModelDetailScreen(
                        state, close, favoriteState = FavoriteActionState(modelId = id, isLoaded = true),
                        onToggleFavorite = onToggleFavorite,
                    )
                }
            },
        ) { _, _, _ -> }
    }
}

private fun modelTurn(component: AssistantDataComponent) = ChatTurn(1, "目录问题").also {
    it.update(ChatReply(listOf(data(component)), ChatReplyStatus.COMPLETE))
}

private fun data(component: AssistantDataComponent) = ChatContentBlock.Data(component)
