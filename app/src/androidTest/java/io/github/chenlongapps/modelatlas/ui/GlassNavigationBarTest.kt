package io.github.chenlongapps.modelatlas.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.chenlongapps.modelatlas.testing.saveRegressionScreenshot
import io.github.chenlongapps.modelatlas.ui.chat.ChatUiState
import io.github.chenlongapps.modelatlas.ui.debug.LensLabBar
import io.github.chenlongapps.modelatlas.ui.debug.LensLabClock
import io.github.chenlongapps.modelatlas.ui.debug.LensMotionLab
import io.github.chenlongapps.modelatlas.ui.navigation.AssistantRevealAnchor
import io.github.chenlongapps.modelatlas.ui.navigation.BottomBarMode
import io.github.chenlongapps.modelatlas.ui.navigation.GlassNavigationItem
import io.github.chenlongapps.modelatlas.ui.navigation.MorphingBottomBar
import io.github.chenlongapps.modelatlas.ui.navigation.NavigationLensSpec
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.roundToInt

/** 主底栏四项胶囊与独立助手按钮的布局和交互。 */
class GlassNavigationBarTest {
    @get:Rule val compose = createComposeRule()

    @Test fun labControlsKeepTheLensPausedAcrossLayerChanges() {
        val clock = LensLabClock().apply { paused = true }
        compose.setContent { LensMotionLab(clock) }
        compose.onNodeWithTag("nav-settings").performClick()
        compose.runOnIdle { repeat(5) { clock.step() } }
        val indicator = compose.onNodeWithTag("nav-indicator")
        val paused = indicator.fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("边界").performClick()
        compose.waitForIdle()
        saveRegressionScreenshot("navigation-lab-bounds")
        compose.onNodeWithText("边界").performClick()
        for (label in listOf("底板", "光场", "高光", "折射", "图标", "阴影", "合成")) {
            compose.onNodeWithText(label).performClick()
            assertEquals(paused, indicator.fetchSemanticsNode().boundsInRoot)
            saveRegressionScreenshot("navigation-layer-$label")
        }
        compose.onNodeWithText("下一帧").performClick()
        assertTrue(indicator.fetchSemanticsNode().boundsInRoot.center.x > paused.center.x)
    }

    @Test fun lensLabLightAt60Hz() = checkLabFrames(dark = false, hz = 60)

    @Test fun lensLabDarkAt120Hz() = checkLabFrames(dark = true, hz = 120)

    private fun checkLabFrames(dark: Boolean, hz: Int) {
        val clock = LensLabClock().apply {
            paused = true
            this.hz = hz
        }
        compose.setContent {
            ModelAtlasTheme(darkTheme = dark, dynamicColor = false) {
                Box(Modifier.widthIn(max = 384.dp).fillMaxWidth()) {
                    LensLabBar(NavigationLensSpec(), clock)
                }
            }
        }
        val lens = compose.onNodeWithTag("nav-indicator")
        val start = lens.fetchSemanticsNode().boundsInRoot
        fun frame(atSixty: Int, label: String): Rect {
            compose.runOnIdle { repeat(atSixty * (hz / 60)) { clock.step() } }
            compose.waitForIdle()
            val bounds = lens.fetchSemanticsNode().boundsInRoot
            saveRegressionScreenshot("navigation-lab-$hz-$label")
            return bounds
        }
        val first = compose.onNodeWithTag("nav-models")
        val last = compose.onNodeWithTag("nav-settings")
        first.performTouchInput { down(center) }
        val held = frame(32, "first")
        assertTrue(held.height > start.height * 1.16f)
        first.performTouchInput { up() }
        frame(48, "rest")
        compose.onNodeWithTag("nav-benchmarks").performClick()
        val tap = frame(5, "tap")
        assertTrue(tap.width > start.width * 1.10f)
        assertTrue(tap.height > start.height)
        val squeeze = frame(13, "squeeze")
        assertTrue(squeeze.width < start.width)
        frame(42, "settled")
        last.performClick()
        frame(5, "cross")
        first.performClick()
        frame(4, "reverse")
        last.performClick()
        val end = frame(60, "last-rest")
        assertEquals(last.fetchSemanticsNode().boundsInRoot.center.x, end.center.x, 1f)
        last.performTouchInput { down(center) }
        val heldEnd = frame(32, "last")
        assertEquals(held.height, heldEnd.height, 1f)
        last.performTouchInput { up() }
        val released = frame(48, "release")
        assertEquals(start.height, released.height, 1f)
        if (InstrumentationRegistry.getArguments().getString("captureLensFrames") == "true") {
            var index = 0
            fun record(count: Int) = repeat(count) { frame(1, "film-${index++}") }
            record(1)
            compose.onNodeWithTag("nav-compare").performClick()
            record(32)
            first.performClick()
            record(6)
            last.performClick()
            record(35)
            last.performTouchInput { down(center) }
            record(18)
            val distance = end.center.x - start.center.x
            repeat(22) {
                last.performTouchInput { moveBy(Offset(-distance / 24f, 0f), delayMillis = 17) }
                record(1)
            }
            last.performTouchInput { up() }
            record(35)
        }
    }

    @Test fun releaseNavigationAt320DpKeepsCircleAndFourTabsUsable() = assertReleaseNavigation(false)

    @Test fun releaseNavigationAt320DpLargeFontDarkRtlKeepsCircleAndFourTabsUsable() = assertReleaseNavigation(true)

    @Test fun compactCircleAlignsWithCapsuleAndSharesLabelBaseline() = assertReleaseNavigation(false, 300.dp)

    @Test fun lensTravelsBetweenTabsWhileHeldAndCommitsOnlyOnRelease() {
        val requests = mutableListOf<Int>()
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ReleaseBar(onNavigate = { requests.add(it) })
            }
        }
        val capsule = compose.onNodeWithTag("glass-navigation-capsule")
        val capsuleBounds = capsule.fetchSemanticsNode().boundsInRoot
        val models = compose.onNodeWithTag("nav-models")
        val compare = compose.onNodeWithTag("nav-compare")
        val start = models.fetchSemanticsNode().boundsInRoot.center - capsuleBounds.topLeft
        val target = compare.fetchSemanticsNode().boundsInRoot.center - capsuleBounds.topLeft
        val betweenTabs = start + (target - start) * 0.70f
        capsule.performTouchInput {
            down(start)
            moveTo(betweenTabs, delayMillis = 150)
        }
        models.assertIsSelected()
        compose.runOnIdle { assertTrue(requests.isEmpty()) }
        val indicator = compose.onNodeWithTag("nav-indicator")
        assertEquals(betweenTabs.x + capsuleBounds.left, indicator.fetchSemanticsNode().boundsInRoot.center.x, 2f)
        saveRegressionScreenshot("navigation-lens-drag")

        capsule.performTouchInput {
            moveTo(target - Offset((target.x - start.x) * 0.09f, 0f), delayMillis = 100)
            up()
        }
        compare.assertIsSelected()
        assertEquals(compare.fetchSemanticsNode().boundsInRoot.center.x, indicator.fetchSemanticsNode().boundsInRoot.center.x, 1f)
        compose.runOnIdle { assertEquals(listOf(2), requests) }
    }

    @Test fun tapStretchesTheLensAndKeepsGeometryWhenReversingMidFlight() {
        compose.setContent { ModelAtlasTheme(dynamicColor = false) { ReleaseBar() } }
        val indicator = compose.onNodeWithTag("nav-indicator")
        val restWidth = indicator.fetchSemanticsNode().boundsInRoot.width
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("nav-settings").performClick()
        compose.mainClock.advanceTimeBy(48)
        compose.waitForIdle()
        saveRegressionScreenshot("navigation-lens-tap-early")
        compose.mainClock.advanceTimeBy(48)
        val moving = indicator.fetchSemanticsNode().boundsInRoot
        assertTrue("点击后透镜应先于目标拉伸", moving.width > restWidth + 1f)
        saveRegressionScreenshot("navigation-lens-tap-midflight")

        compose.onNodeWithTag("nav-benchmarks").performClick()
        val before = indicator.fetchSemanticsNode().boundsInRoot.center.x
        compose.mainClock.advanceTimeByFrame()
        val reversed = indicator.fetchSemanticsNode().boundsInRoot.center.x
        assertTrue("反向切换不能跳变", Math.abs(reversed - before) < 24f)

        compose.mainClock.autoAdvance = true
        val target = compose.onNodeWithTag("nav-benchmarks").assertIsSelected().fetchSemanticsNode().boundsInRoot
        val settled = indicator.fetchSemanticsNode().boundsInRoot
        assertEquals(target.center.x, settled.center.x, 1f)
        assertTrue("落位后应恢复标签宽度", Math.abs(settled.width - restWidth) < 2f)
    }

    @Test fun fallbackLensKeepsTheSameMotionWithoutGlass() {
        compose.setContent { ModelAtlasTheme(dynamicColor = false) { ReleaseBar(sampleBackdrop = false) } }
        val indicator = compose.onNodeWithTag("nav-indicator").assertIsDisplayed()
        compose.onNodeWithTag("nav-compare").performClick().assertIsSelected()
        val target = compose.onNodeWithTag("nav-compare").fetchSemanticsNode().boundsInRoot
        val lens = indicator.fetchSemanticsNode().boundsInRoot
        assertEquals(target.center.x, lens.center.x, 1f)
        assertTrue(lens.width > 1f)
    }

    @Test fun holdingTheLensLiftsItAndReleasingRestoresTheRestingHeight() {
        compose.setContent { ModelAtlasTheme(dynamicColor = false) { ReleaseBar() } }
        val models = compose.onNodeWithTag("nav-models")
        val indicator = compose.onNodeWithTag("nav-indicator")
        val capsule = compose.onNodeWithTag("glass-navigation-capsule")
        val restHeight = indicator.fetchSemanticsNode().boundsInRoot.height
        val restCapsule = capsule.fetchSemanticsNode().boundsInRoot
        models.performTouchInput {
            down(center)
            advanceEventTime(160)
        }
        val held = indicator.fetchSemanticsNode().boundsInRoot
        assertTrue("按住透镜应轻微膨胀", held.height > restHeight + 0.5f)
        val heldCapsule = capsule.fetchSemanticsNode().boundsInRoot
        assertTrue("按住时整条底栏应放大", heldCapsule.width > restCapsule.width + 1f)
        assertTrue("按住时整条底栏应放大", heldCapsule.height > restCapsule.height + 1f)
        saveRegressionScreenshot("navigation-bar-press")
        models.performTouchInput { up() }
        val released = indicator.fetchSemanticsNode().boundsInRoot
        assertTrue("松手后应恢复静止高度", Math.abs(released.height - restHeight) < 1f)
    }

    @Test fun latestTapWinsDuringPagerAnimation() {
        compose.setContent { ModelAtlasTheme(dynamicColor = false) { ReleaseBar() } }
        compose.onNodeWithTag("nav-models").assertIsSelected()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("nav-settings").performClick()
        compose.mainClock.advanceTimeBy(48)
        compose.onNodeWithTag("nav-benchmarks").performClick()
        compose.onNodeWithTag("nav-compare").performClick()
        compose.mainClock.autoAdvance = true

        val target = compose.onNodeWithTag("nav-compare").assertIsSelected().fetchSemanticsNode().boundsInRoot
        val lens = compose.onNodeWithTag("nav-indicator").fetchSemanticsNode().boundsInRoot
        assertEquals(target.center.x, lens.center.x, 1f)
    }

    @Test fun assistantHoldCancelAndQuickReleaseKeepTheSameTouchTarget() {
        lateinit var anchor: AssistantRevealAnchor
        var clicks = 0
        compose.setContent {
            ModelAtlasTheme { ReleaseBar(onOpenChat = { clicks++ }, onAnchor = { anchor = it }) }
        }
        val button = compose.onNodeWithTag("nav-chat")
        val bounds = button.fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        button.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(320)
        assertEquals(1.04f, anchor.innerScale(), 0.002f)
        assertEquals(bounds, button.fetchSemanticsNode().boundsInRoot)
        button.performTouchInput { moveTo(Offset(-width.toFloat(), 0f)); up() }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(0, clicks)
        assertEquals(1f, anchor.innerScale(), 0.002f)
        button.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(64)
        assertEquals(1, clicks)
        assertTrue(anchor.innerScale() > 1.02f)
        compose.mainClock.advanceTimeBy(96)
        assertTrue(anchor.innerScale() in 0.98f..0.999f)
        compose.mainClock.advanceTimeBy(800)
        assertEquals(1f, anchor.innerScale(), 0.002f)
    }

    @Test fun assistantMorphKeepsAnInFlightNavigationRequest() {
        var mode by mutableStateOf(BottomBarMode.Navigation)
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ReleaseBar(
                    mode = mode,
                    onNavigate = { repeat(30) { withFrameNanos {} } },
                    onOpenChat = { mode = BottomBarMode.Chat },
                )
            }
        }
        compose.onNodeWithTag("nav-models").assertIsSelected()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("nav-settings").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("nav-chat").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("chat-input").assertIsDisplayed()
        compose.runOnIdle { mode = BottomBarMode.Navigation }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("nav-settings").assertIsSelected()
    }

    @Test fun pagerSwipeMovesTheLensBeforeThePageChanges() {
        compose.setContent { ModelAtlasTheme(dynamicColor = false) { ReleaseBar() } }
        fun centerX(tag: String): Float = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.center.x
        val start = centerX("nav-models")
        val end = centerX("nav-benchmarks")
        val pager = compose.onNodeWithTag("navigation-test-pager")
        pager.performTouchInput {
            down(center)
            moveBy(Offset(-width * 0.3f, 0f), delayMillis = 120)
        }
        compose.onNodeWithTag("nav-models").assertIsSelected()
        assertTrue(centerX("nav-indicator") in (start + 2f)..(end - 2f))
        pager.performTouchInput { up() }
    }

    @Test fun lensSamplesThemedLabelsAndLivePagePixels() {
        var pageColor by mutableStateOf(Color(0xFF1C9A55))
        compose.setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFFA91646))) {
                ReleaseBar(pageColor = pageColor)
            }
        }
        val capsule = compose.onNodeWithTag("glass-navigation-capsule")
        val bounds = capsule.fetchSemanticsNode().boundsInRoot
        val lens = compose.onNodeWithTag("nav-indicator").fetchSemanticsNode().boundsInRoot
        val tabLeft = (lens.left - bounds.left).roundToInt()
        val tabRight = (lens.right - bounds.left).roundToInt()
        val y = (lens.center.y - bounds.top).roundToInt()
        val x = tabLeft + (lens.width * 0.25f).roundToInt()

        val green = capsule.captureToImage().toPixelMap()
        var tintedPixels = 0
        for (row in 0 until green.height) {
            for (column in tabLeft until tabRight) {
                val pixel = green[column, row]
                if (pixel.red - pixel.green > 0.22f && pixel.red - pixel.blue > 0.15f) tintedPixels++
            }
        }
        assertTrue("透镜应采到主题着色后的图标和文字", tintedPixels >= 12)
        compose.runOnIdle { pageColor = Color(0xFF1C559A) }
        val blue = capsule.captureToImage().toPixelMap()
        assertTrue("同一透镜应即时采到页面颜色变化", green[x, y].green - blue[x, y].green > 0.10f)
        assertTrue(blue[x, y].blue - green[x, y].blue > 0.10f)
    }

    @Test fun darkBarLiftsAndBrightensUnderPress() {
        compose.setContent {
            ModelAtlasTheme(darkTheme = true, dynamicColor = false) { ReleaseBar(bottomMargin = 16.dp) }
        }
        val capsule = compose.onNodeWithTag("glass-navigation-capsule")
        val models = compose.onNodeWithTag("nav-models")
        val restBounds = capsule.fetchSemanticsNode().boundsInRoot
        val restImage = capsule.captureToImage().toPixelMap()
        val restLuminance = averageLuminance(restImage)
        saveRegressionScreenshot("navigation-bar-rest-dark")
        models.performTouchInput {
            down(center)
            advanceEventTime(160)
        }
        val pressedBounds = capsule.fetchSemanticsNode().boundsInRoot
        assertTrue("深色底栏按压后应放大", pressedBounds.width > restBounds.width + 1f)
        val pressedImage = capsule.captureToImage().toPixelMap()
        val pressedLuminance = averageLuminance(pressedImage)
        assertTrue(
            "深色底栏按压后应整体变亮 rest=$restLuminance pressed=$pressedLuminance",
            pressedLuminance > restLuminance + 0.004f,
        )
        // 第一、二格之间沿纵向跨过原 4 dp 裁切线，避开底板描边、图标和透镜本身。
        val x = (pressedImage.width * 0.28f).roundToInt()
        val outer = (pressedImage.height * 0.045f).roundToInt()
        val inner = (pressedImage.height * 0.11f).roundToInt()
        for (row in listOf(outer, pressedImage.height - 1 - outer)) {
            val near = if (row == outer) inner else pressedImage.height - 1 - inner
            val jump = pressedImage[x, near].green - pressedImage[x, row].green
            assertTrue("光场在内缩处不应出现暗带，亮度跳变 $jump", jump < 0.05f)
        }
        saveRegressionScreenshot("navigation-bar-press-dark")
        models.performTouchInput { up() }
    }

    private fun averageLuminance(pixels: androidx.compose.ui.graphics.PixelMap): Float {
        var sum = 0f
        var count = 0
        for (y in 0 until pixels.height) {
            for (x in 0 until pixels.width) {
                val color = pixels[x, y]
                if (color.alpha < 0.5f) continue
                sum += 0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
                count++
            }
        }
        return if (count == 0) 0f else sum / count
    }

    private fun assertReleaseNavigation(largeRtl: Boolean, width: Dp = 320.dp) {
        var minimumPixels = 0f
        var opens = 0
        compose.setContent {
            val density = LocalDensity.current
            minimumPixels = with(density) { 48.dp.toPx() }
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, if (largeRtl) 2f else 1f),
                LocalLayoutDirection provides if (largeRtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                ModelAtlasTheme(darkTheme = largeRtl, dynamicColor = false) {
                    ReleaseBar(onOpenChat = { opens++ }, width = width)
                }
            }
        }
        val ai = compose.onNodeWithTag("nav-chat").fetchSemanticsNode().boundsInRoot
        val capsule = compose.onNodeWithTag("glass-navigation-capsule").fetchSemanticsNode().boundsInRoot
        assertEquals(ai.width, ai.height, 1f)
        assertEquals(capsule.center.y, ai.center.y, 1f)
        if (!largeRtl) {
            assertEquals(capsule.top, ai.top, 1f)
            assertEquals(capsule.bottom, ai.bottom, 1f)
            assertLabelBaselineAligned()
        }
        // 胶囊在起始侧，AI 圆形入口在末侧。
        assertTrue(if (largeRtl) ai.right < capsule.left else ai.left > capsule.right)
        for (tag in listOf("nav-chat", "nav-models", "nav-benchmarks", "nav-compare", "nav-settings")) {
            val bounds = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue("$tag width < 48dp", bounds.width >= minimumPixels - 1f)
            assertTrue("$tag height < 48dp", bounds.height >= minimumPixels - 1f)
        }
        compose.onNodeWithTag("nav-debug").assertDoesNotExist()
        compose.onNodeWithTag("nav-models").assertIsSelected()
        compose.onNodeWithTag("nav-chat").performClick()
        compose.runOnIdle { assertEquals(1, opens) }
        compose.onNodeWithTag("nav-models").assertIsSelected()
        compose.onNodeWithTag("nav-indicator").assertIsDisplayed()
        val screenshotVariant = when {
            largeRtl -> "large-dark-rtl"
            width < 320.dp -> "compact"
            else -> "light"
        }
        saveRegressionScreenshot("navigation-release-$screenshotVariant-ai-button")
        compose.onNodeWithTag("nav-settings").performClick().assertIsSelected()
        val indicator = compose.onNodeWithTag("nav-indicator").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val settings = compose.onNodeWithTag("nav-settings").fetchSemanticsNode().boundsInRoot
        assertEquals(settings.center.x, indicator.center.x, 1f)
        saveRegressionScreenshot("navigation-release-$screenshotVariant-settings")
    }

    private fun assertLabelBaselineAligned() {
        fun labelBaseline(tag: String, label: String): Float {
            val node = compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals(1, layout.lineCount)
            return node.fetchSemanticsNode().boundsInRoot.top + layout.firstBaseline
        }
        assertEquals(labelBaseline("nav-settings", "设置"), labelBaseline("nav-chat", "助手"), 1f)
    }

    @Test fun navigationBarMorphsIntoComposerWithoutMovingCapsuleOrButton() {
        var mode by mutableStateOf(BottomBarMode.Navigation)
        var chat by mutableStateOf(ChatUiState(modelId = "model"))
        var sends = 0
        var stops = 0
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ReleaseBar(
                    mode = mode,
                    chatState = chat,
                    onOpenChat = { mode = BottomBarMode.Chat },
                    onChatInput = { chat = chat.copy(input = it) },
                    onSend = { sends++ },
                    onStop = { stops++ },
                )
            }
        }
        val navCapsule = compose.onNodeWithTag("glass-navigation-capsule").fetchSemanticsNode().boundsInRoot
        val ai = compose.onNodeWithTag("nav-chat").fetchSemanticsNode().boundsInRoot

        compose.onNodeWithTag("nav-chat").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("chat-input").assertIsDisplayed()
        compose.onNodeWithTag("nav-models").assertDoesNotExist()
        compose.onNodeWithTag("nav-indicator").assertDoesNotExist()
        val chatCapsule = compose.onNodeWithTag("glass-navigation-capsule").fetchSemanticsNode().boundsInRoot
        // 水平位置与宽度保持连续，仅高度随内容变化。
        assertEquals(navCapsule.left, chatCapsule.left, 1f)
        assertEquals(navCapsule.right, chatCapsule.right, 1f)
        assertEquals(navCapsule.height, chatCapsule.height, 1f)
        val back = compose.onNodeWithTag("chat-exit").assertIsDisplayed().assertIsEnabled()
        assertEquals(ai, back.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { chat = chat.copy(input = " \n ") }
        assertEquals(ai, back.assertIsEnabled().fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { chat = chat.copy(input = "") }

        compose.onNodeWithTag("chat-input").performTextInput("问题")
        compose.onNodeWithTag("chat-send").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, sends) }

        compose.runOnIdle { chat = chat.copy(isGenerating = true) }
        compose.onNodeWithTag("chat-stop").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("chat-stop").performClick()
        compose.runOnIdle { assertEquals(1, stops) }

        compose.runOnIdle { chat = chat.copy(isGenerating = false) }
        compose.onNodeWithTag("chat-send").assertIsDisplayed()
        saveRegressionScreenshot("navigation-morph-chat")

        compose.runOnIdle { mode = BottomBarMode.Navigation }
        compose.waitForIdle()
        compose.onNodeWithTag("nav-chat").assertIsDisplayed()
        compose.onNodeWithTag("chat-input").assertDoesNotExist()
        val restored = compose.onNodeWithTag("glass-navigation-capsule").fetchSemanticsNode().boundsInRoot
        assertEquals(navCapsule.left, restored.left, 1f)
        assertEquals(navCapsule.right, restored.right, 1f)
    }

    @Test fun chatActionAnimatesThemeColorsAndDrawsDifferentSendAndStopGlyphs() {
        val scheme = lightColorScheme()
        var chat by mutableStateOf(ChatUiState(input = "问题"))
        var actionDiameter = 0f
        compose.setContent {
            actionDiameter = with(LocalDensity.current) { 56.dp.toPx() }
            MaterialTheme(colorScheme = scheme) {
                ReleaseBar(mode = BottomBarMode.Chat, chatState = chat, sampleBackdrop = false)
            }
        }
        val send = compose.onNodeWithTag("chat-send")
        assertEquals(actionDiameter, send.fetchSemanticsNode().boundsInRoot.width, 1f)
        val disabled = send.assertIsNotEnabled().captureToImage().toPixelMap()
        val x = disabled.width / 2
        val y = disabled.height / 2
        val besideGlyph = disabled.width / 4
        assertEquals(scheme.surfaceContainerHigh, disabled[besideGlyph, y])
        assertNotEquals(disabled[besideGlyph, y], disabled[x, y])

        compose.mainClock.autoAdvance = false
        compose.runOnIdle { chat = chat.copy(modelId = "model") }
        compose.mainClock.advanceTimeBy(96)
        val inBetween = send.assertIsEnabled().captureToImage().toPixelMap()[besideGlyph, y]
        assertNotEquals(scheme.surfaceContainerHigh, inBetween)
        assertNotEquals(scheme.primaryContainer, inBetween)
        compose.mainClock.advanceTimeBy(192)
        val enabled = send.captureToImage().toPixelMap()
        assertEquals(scheme.primaryContainer, enabled[besideGlyph, y])
        assertEquals(scheme.onPrimaryContainer, enabled[x, y])
        val insideStopCorner = disabled.width / 14
        assertEquals(scheme.primaryContainer, enabled[x + insideStopCorner, y + insideStopCorner])

        compose.mainClock.autoAdvance = true
        compose.runOnIdle { chat = chat.copy(isGenerating = true) }
        val stop = compose.onNodeWithTag("chat-stop").assertIsEnabled().captureToImage().toPixelMap()
        assertEquals(scheme.primaryContainer, stop[besideGlyph, y])
        assertEquals(scheme.onPrimaryContainer, stop[x + insideStopCorner, y + insideStopCorner])

        compose.runOnIdle { chat = chat.copy(isGenerating = false, input = "第一行\n第二行") }
        val expandedSend = send.captureToImage().toPixelMap()
        val nearEdge = expandedSend.width / 12
        val centerY = expandedSend.height / 2
        assertEquals(scheme.primaryContainer, expandedSend[nearEdge, centerY])

        compose.runOnIdle { chat = chat.copy(isGenerating = true) }
        val expandedStop = compose.onNodeWithTag("chat-stop").captureToImage().toPixelMap()
        assertEquals(expandedSend.width, expandedStop.width)
        assertEquals(expandedSend.height, expandedStop.height)
        assertEquals(scheme.primaryContainer, expandedStop[nearEdge, centerY])
    }

    @Test fun multilineDraftMorphsInPlaceAndStopsAtTheFieldLimit() {
        var mode by mutableStateOf(BottomBarMode.Chat)
        var chat by mutableStateOf(ChatUiState(modelId = "model", input = "短问题"))
        var density = 0f
        var sends = 0
        compose.setContent {
            density = LocalDensity.current.density
            ModelAtlasTheme(dynamicColor = false) {
                ReleaseBar(
                    mode = mode,
                    chatState = chat,
                    onChatInput = { chat = chat.copy(input = it) },
                    onSend = { sends++ },
                )
            }
        }
        val plate = compose.onNodeWithTag("glass-navigation-capsule")
        val input = compose.onNodeWithTag("chat-input")
        val send = compose.onNodeWithTag("chat-send").assertIsEnabled()
        val compact = plate.fetchSemanticsNode().boundsInRoot
        val editorId = input.fetchSemanticsNode().id
        val compactAction = send.fetchSemanticsNode().boundsInRoot
        assertEquals(56f * density, compactAction.width, 1f)
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { chat = chat.copy(input = "第一行\n第二行\n第三行") }
        compose.mainClock.advanceTimeBy(96)
        val midway = plate.fetchSemanticsNode().boundsInRoot
        val movingAction = send.fetchSemanticsNode().boundsInRoot
        compose.mainClock.advanceTimeBy(400)
        val expanded = plate.fetchSemanticsNode().boundsInRoot
        val dockedAction = send.fetchSemanticsNode().boundsInRoot
        assertTrue(midway.width in (compact.width + 1f)..(expanded.width - 1f))
        assertTrue(midway.height in (compact.height + 1f)..(expanded.height - 1f))
        assertTrue(movingAction.center.x in (dockedAction.center.x + 1f)..(compactAction.center.x - 1f))
        val morphFraction = (midway.width - compact.width) / (expanded.width - compact.width)
        assertEquals(compactAction.width - (compactAction.width - dockedAction.width) * morphFraction, movingAction.width, 1f)
        assertEquals(48f * density, dockedAction.width, 1f)
        assertEquals(dockedAction.width, dockedAction.height, 1f)
        assertTrue(dockedAction.right < expanded.right && dockedAction.bottom < expanded.bottom)
        val field = input.fetchSemanticsNode().boundsInRoot
        assertTrue(field.bottom > dockedAction.top && field.right <= dockedAction.left)
        assertEquals(field.height + 8f * density, expanded.height, 1f)
        assertEquals(editorId, input.fetchSemanticsNode().id)
        // The docked action remains tappable near its edge.
        send.performTouchInput { click(Offset(2.dp.toPx(), center.y)) }
        compose.runOnIdle { assertEquals(1, sends) }

        compose.runOnIdle { chat = chat.copy(input = "短问题") }
        compose.mainClock.advanceTimeBy(96)
        assertTrue(send.fetchSemanticsNode().boundsInRoot.width in (dockedAction.width + 1f)..(compactAction.width - 1f))
        compose.mainClock.advanceTimeBy(400)
        assertEquals(compactAction, send.fetchSemanticsNode().boundsInRoot)

        compose.mainClock.autoAdvance = true
        input.performTextInput("\n" + "更多内容\n".repeat(12))
        // 240 dp test viewport: the text viewport is at most 30% of the height.
        assertTrue(input.fetchSemanticsNode().boundsInRoot.height <= 72f * density + 1f)
        val capped = plate.fetchSemanticsNode().boundsInRoot
        input.performTextInput("末尾仍可编辑\n".repeat(4))
        assertEquals(capped, plate.fetchSemanticsNode().boundsInRoot)
        input.performTouchInput { click(Offset(2.dp.toPx(), 2.dp.toPx())) }
        // With the cursor previously at the end, even the top of the viewport shows a later line.
        assertTrue(input.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange].start > 0)
        compose.runOnIdle { chat = chat.copy(isGenerating = true) }
        val stop = compose.onNodeWithTag("chat-stop").assertIsEnabled()
        assertEquals(dockedAction, stop.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { mode = BottomBarMode.Navigation }
        compose.waitForIdle()
        compose.onNodeWithTag("nav-chat").assertIsDisplayed()
    }

    @Composable
    private fun ReleaseBar(
        mode: BottomBarMode = BottomBarMode.Navigation,
        chatState: ChatUiState = ChatUiState(),
        pageColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
        onNavigate: suspend (Int) -> Unit = {},
        onOpenChat: () -> Unit = {},
        onChatInput: (String) -> Unit = {},
        onSend: () -> Unit = {},
        onStop: () -> Unit = {},
        onAnchor: ((AssistantRevealAnchor) -> Unit)? = null,
        sampleBackdrop: Boolean = true,
        width: Dp = 320.dp,
        bottomMargin: Dp = 0.dp,
    ) {
        val items = listOf(GlassNavigationItem.Models, GlassNavigationItem.Benchmarks, GlassNavigationItem.Compare, GlassNavigationItem.Settings)
        val pager = rememberPagerState(pageCount = { items.size })
        val backdrop = rememberLayerBackdrop { drawContent() }
        val latestChat = rememberUpdatedState(chatState)
        Box(Modifier.requiredSize(width, 240.dp).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 16.dp)) {
            HorizontalPager(pager, Modifier.fillMaxSize().testTag("navigation-test-pager").layerBackdrop(backdrop)) {
                Box(Modifier.fillMaxSize().background(pageColor))
            }
            MorphingBottomBar(
                mode = mode,
                pagerState = pager,
                items = items,
                backdrop = backdrop.takeIf { sampleBackdrop },
                chatState = latestChat,
                onNavigate = {
                    onNavigate(it)
                    pager.animateScrollToPage(it)
                },
                onModelsDoubleClick = {},
                onToggleChat = onOpenChat,
                onActionAnchor = onAnchor,
                onChatInput = onChatInput,
                onSend = onSend,
                onStop = onStop,
                modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = bottomMargin),
            )
        }
    }
}
