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
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.pressBack
import io.github.chenlongapps.modelatlas.ui.ModelAtlasScaffold
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import org.junit.Rule
import org.junit.Test

class DebugComponentsScreenTest {
    @get:Rule val compose = createComposeRule()
    private val info = DebugDeviceInfo(
        "1.0-debug", 1, "io.github.chenlongapps.modelatlas.debug", true, "Google", "Pixel Test", "17", 37,
    )

    @Test fun allNativeComponentTypesRenderFromFixedSamples() {
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) { DebugComponentsScreen(onBack = {}) }
        }
        compose.onNodeWithText("以下为固定示例数据", substring = true).assertIsDisplayed()
        debugComponentSamples.forEach { sample ->
            compose.onNodeWithTag("debug-components-content")
                .performScrollToNode(hasTestTag("debug-component-${sample.id}"))
            compose.onNodeWithTag("debug-component-${sample.id}").assertIsDisplayed()
            compose.onNode(hasTestTag("chat-data:${sample.component.type.wireName}") and
                hasAnyAncestor(hasTestTag("debug-component-${sample.id}"))).assertExists()
        }
    }

    @Test fun componentsPageOpensFromDebugAndBackRestoresDebug() {
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelAtlasScaffold(
                    debugContent = { _, back, openDatabase, openComponents ->
                        DebugScreen(
                            DebugUiState(), info, {}, {}, back,
                            onOpenDatabase = openDatabase, onOpenComponents = openComponents,
                        )
                    },
                    componentsContent = { close -> DebugFeature.ComponentsContent(close) },
                ) { _, _, _ -> }
            }
        }
        openDebug()
        compose.onNodeWithTag("debug-content").performScrollToNode(hasTestTag("debug-components-entry"))
        compose.onNodeWithTag("debug-components-entry").performClick()
        compose.onNodeWithTag("debug-components-screen").assertIsDisplayed()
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
                    Box(Modifier.width(320.dp)) { DebugComponentsScreen(onBack = {}) }
                }
            }
        }
        debugComponentSamples.forEach { sample ->
            compose.onNodeWithTag("debug-components-content")
                .performScrollToNode(hasTestTag("debug-component-${sample.id}"))
            compose.onNodeWithTag("debug-component-${sample.id}").assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("返回").assertIsDisplayed()
    }

    private fun openDebug() {
        compose.onNodeWithTag("nav-settings").performClick().assertIsSelected()
        compose.onNodeWithTag("settings-content").performScrollToNode(hasTestTag("settings-debug"))
        compose.onNodeWithTag("settings-debug").assertIsDisplayed().performClick()
    }
}