package io.github.chenlongapps.modelatlas.ui.update

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.update.AppRelease
import io.github.chenlongapps.modelatlas.update.AppUpdateState
import io.github.chenlongapps.modelatlas.update.CheckError
import io.github.chenlongapps.modelatlas.update.Stage
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AppUpdateDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightChinese() = exercise(Locale.SIMPLIFIED_CHINESE, false)
    @Test fun darkEnglish() = exercise(Locale.US, true)

    @Test fun undatedReleaseAndNetworkError() {
        val release = AppRelease(2, "1.1.0", 1000, "a".repeat(64), null, "")
        val state = mutableStateOf(AppUpdateState("1.0.0", Stage.Available, release))
        compose.setContent {
            ModelAtlasTheme { AppUpdateDialog(state.value, {}, {}, {}, {}, {}, {}) }
        }
        compose.onNodeWithTag("update-primary").assertExists()
        compose.onNodeWithText(" · ", substring = true).assertDoesNotExist()
        compose.runOnIdle {
            state.value = AppUpdateState("1.0.0", Stage.CheckFailed, checkError = CheckError.Network)
        }
        compose.onNode(hasText("网络连接失败，请重试") or hasText("Connection failed. Please try again.")).assertExists()
    }

    @Test fun checkingAndCurrentKeepTheOpeningHeightAndDismissOnce() {
        val state = mutableStateOf(AppUpdateState())
        var dismissed = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ModelAtlasTheme {
                AppUpdateDialog(state.value, { dismissed++ }, {}, {}, {}, {}, {})
            }
        }
        val dialog = compose.onNodeWithTag("update-dialog")
        fun height() = dialog.fetchSemanticsNode().size.height
        compose.mainClock.advanceTimeBy(48)
        val initial = height()
        compose.runOnIdle { state.value = AppUpdateState("1.0.0", Stage.Checking) }
        compose.mainClock.advanceTimeBy(240)
        assertEquals(initial, height())
        compose.runOnIdle { state.value = state.value.copy(stage = Stage.Current) }
        repeat(6) {
            compose.mainClock.advanceTimeBy(48)
            assertEquals(initial, height())
        }
        compose.onNode(hasText("关闭") or hasText("Close")).performClick()
        compose.mainClock.advanceTimeBy(240)
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    private fun exercise(locale: Locale, dark: Boolean) {
        val release = AppRelease(2, "1.1.0", 1000, "a".repeat(64), "2026-05-01T12:00:00Z", "Notes\n".repeat(150))
        val stage = mutableStateOf(Stage.Available)
        var installs = 0
        compose.setContent {
            val config = Configuration(LocalConfiguration.current).apply { setLocale(locale) }
            val context = LocalContext.current.createConfigurationContext(config)
            CompositionLocalProvider(LocalConfiguration provides config, LocalContext provides context) {
                ModelAtlasTheme(darkTheme = dark, dynamicColor = false) {
                    AppUpdateDialog(AppUpdateState("1.0.0", stage.value, release, 500, true),
                        {}, {}, {}, { stage.value = Stage.Downloading }, { stage.value = Stage.Available }, { installs++ })
                }
            }
        }
        compose.onNodeWithText(if (dark) "Update now" else "立即更新").performScrollTo().performClick()
        compose.onNodeWithText(if (dark) "Cancel download" else "取消下载").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(Stage.Available, stage.value); stage.value = Stage.Verifying }
        compose.onNodeWithTag("update-primary").assertDoesNotExist()
        compose.runOnIdle { stage.value = Stage.ReadyToInstall }
        compose.onNodeWithText(if (dark) "Install update" else "安装更新").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, installs) }
    }
}
