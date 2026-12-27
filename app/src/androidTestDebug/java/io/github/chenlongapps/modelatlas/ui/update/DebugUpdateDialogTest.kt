package io.github.chenlongapps.modelatlas.ui.update

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.settings.SettingsScreen
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.update.AppRelease
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DebugUpdateDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun openCheckRetryAndCloseWithoutInstall() {
        val show = mutableStateOf(false)
        val state = mutableStateOf(DebugCheck(checking = true))
        var retries = 0
        compose.setContent {
            ModelAtlasTheme {
                SettingsScreen(0.dp, {}, update = UpdateRow(R.string.debug_update_title, state.value.summary, ""),
                    onShowUpdate = { show.value = true })
                if (show.value) DebugUpdateDialog(state.value, { retries++ }) { show.value = false }
            }
        }
        compose.onNodeWithTag("settings-update").performScrollTo().performClick()
        val retry = compose.onNodeWithTag("debug-update-check")
        retry.assertIsNotEnabled()
        compose.runOnIdle {
            state.value = DebugCheck(checkedAt = Instant.EPOCH, error = R.string.update_service_error, detail = "HTTP 503")
        }
        compose.onNodeWithText("HTTP 503").assertExists()
        retry.performClick()
        val release = AppRelease(3, "0.1.2", 1000, "a".repeat(64), null, "")
        compose.runOnIdle {
            assertEquals(1, retries)
            state.value = DebugCheck("0.1.2-debug", checkedAt = Instant.EPOCH, release = release)
        }
        compose.onNodeWithText("GitHub Pages", substring = true).assertExists()
        compose.onNodeWithText("0.1.2-debug", substring = true).assertExists()
        compose.runOnIdle {
            state.value = state.value.copy(release = release.copy(published = Instant.EPOCH.toString(), notes = "Release notes test"))
        }
        compose.onNodeWithText("Release notes test").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("update-primary").assertDoesNotExist()
        compose.onNode(hasText("关闭") or hasText("Close")).performClick()
        retry.assertDoesNotExist()
    }
}
