package io.github.chenlongapps.modelatlas.ui.settings

import android.content.res.Configuration
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.data.model.ThemeMode
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.ui.update.UpdateRow
import java.util.Locale
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SettingsScreenTest {
    @get:Rule val compose = createComposeRule()
    private val enabled = mutableStateOf(false)
    private val canEdit = mutableStateOf(true)
    private val readError = mutableStateOf(false)
    private var changes = 0

    @Test fun groupedRowsShowCurrentPreferencesAndOpenUpdate() {
        var opens = 0
        show(themeMode = ThemeMode.Dark, update = UpdateRow(R.string.update_title, R.string.update_available, "1.2", true)) {
            opens++
        }
        compose.onNodeWithTag("settings-appearance").assertTextContains("深色")
        compose.onNodeWithTag("settings-language").assertTextContains("跟随系统")
        compose.onNodeWithTag("settings-update").performScrollTo()
            .assertTextContains("1.2").assertTextContains("发现新版本").performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test fun aboutLinksOpenTheDeveloperRepositoryIssuesAndReleases() {
        val urls = mutableListOf<String>()
        compose.setContent {
            ModelAtlasTheme(dynamicColor = true) {
                AboutScreen("1.2 (3)", {}, {}, { urls.add(it) })
            }
        }
        compose.onNodeWithText("1.2 (3)").assertIsDisplayed()
        for (label in listOf("chenlongapps", "chenlongapps/model-atlas-android", "问题反馈", "更新日志")) {
            compose.onNodeWithTag("about-content").performScrollToNode(hasText(label))
            compose.onNodeWithText(label).performClick()
        }
        val owner = "https://github.com/chenlongapps"
        val repo = "$owner/model-atlas-android"
        compose.runOnIdle { assertEquals(listOf(owner, repo, "$repo/issues", "$repo/releases"), urls) }
    }

    @Test fun defaultsToOffAndWholeRowTogglesExactlyOnce() {
        show()
        compose.onNodeWithTag("settings-navigation-auto-hide").assertIsOff().performClick().assertIsOn()
        compose.runOnIdle { assertEquals(1, changes) }
        compose.onNodeWithTag("settings-navigation-auto-hide").performClick().assertIsOff()
        compose.runOnIdle { assertEquals(2, changes) }
    }

    @Test fun loadingDisablesToggleAndReadErrorOffersRetry() {
        canEdit.value = false
        show()
        compose.onNodeWithTag("settings-navigation-auto-hide").assertIsNotEnabled().assertIsOff()
        compose.runOnIdle { readError.value = true }
        compose.onNodeWithText("重试").performClick()
        compose.onNodeWithTag("settings-navigation-auto-hide").assertIsEnabled().performClick().assertIsOn()
    }

    @Test fun darkNarrowDoubleFontRtlKeepsFullTextAndTouchTarget() {
        show(dark = true, largeRtl = true)
        assertLabels()
        compose.onNodeWithTag("settings-navigation-auto-hide").performClick().assertIsOn()
    }

    @Test fun dynamicColorsKeepLabelsAndToggleUsable() {
        show(dynamic = true)
        assertLabels()
        compose.onNodeWithTag("settings-navigation-auto-hide").performClick().assertIsOn()
    }

    @Test fun englishLanguageRowAndSwitchWrapAtDoubleFontInDarkRtl() {
        show(dark = true, largeRtl = true, english = true, themeMode = ThemeMode.Dark)
        listOf("Language", "Follow system", "Auto-hide bottom navigation", "Scroll down to hide it and up to show it")
            .forEach(::assertFullText)
        compose.onNodeWithTag("settings-language").assertIsDisplayed()
    }

    private fun assertLabels() {
        listOf("底部导航栏自动隐藏", "向下滚动时隐藏，反向滚动时显示").forEach(::assertFullText)
        val bounds = compose.onNodeWithTag("settings-navigation-auto-hide").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            with(compose.density) {
                assertTrue(bounds.width >= 48.dp.toPx())
                assertTrue(bounds.height >= 48.dp.toPx())
            }
        }
    }

    private fun assertFullText(text: String) {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        assertFalse(layout.didOverflowHeight)
        repeat(layout.lineCount) { line ->
            assertTrue(layout.getLineLeft(line) >= -1f)
            assertTrue(layout.getLineRight(line) <= layout.size.width + 1f)
            assertFalse(layout.isLineEllipsized(line))
        }
        assertEquals(text.length, layout.getLineEnd(layout.lineCount - 1))
    }

    private fun show(
        dark: Boolean = false, dynamic: Boolean = false, largeRtl: Boolean = false, english: Boolean = false,
        themeMode: ThemeMode = ThemeMode.System, update: UpdateRow? = null, onShowUpdate: () -> Unit = {},
    ) {
        compose.setContent {
            val density = LocalDensity.current
            val context = LocalContext.current
            val configuration = Configuration(LocalConfiguration.current).apply {
                setLocale(if (english) Locale.ENGLISH else Locale.SIMPLIFIED_CHINESE)
            }
            CompositionLocalProvider(
                LocalContext provides context.createConfigurationContext(configuration),
                LocalConfiguration provides configuration,
                LocalDensity provides Density(density.density, if (largeRtl) 2f else 1f),
                LocalLayoutDirection provides if (largeRtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                ModelAtlasTheme(darkTheme = dark, dynamicColor = dynamic) {
                    SettingsScreen(
                        bottomOverlayPadding = 96.dp,
                        onShowAbout = {},
                        themeMode = themeMode,
                        update = update,
                        onShowUpdate = onShowUpdate,
                        modifier = if (largeRtl) Modifier.requiredWidth(320.dp) else Modifier,
                        navigationAutoHideEnabled = enabled.value,
                        onNavigationAutoHideChange = { enabled.value = it; changes++ },
                        canEdit = canEdit.value,
                        hasReadError = readError.value,
                        onRetry = { readError.value = false; canEdit.value = true },
                    )
                }
            }
        }
    }
}
