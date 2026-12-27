package io.github.chenlongapps.modelatlas.ui.update

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.ModelAtlasScaffold
import io.github.chenlongapps.modelatlas.ui.debug.DebugDeviceInfo
import io.github.chenlongapps.modelatlas.ui.debug.DebugScreen
import io.github.chenlongapps.modelatlas.ui.debug.DebugUiState
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.update.AppRelease
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DebugUpdateScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyMatchingBytesArePublishedToDownloads() = runBlocking(Dispatchers.IO) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val release = AppRelease(3, "0.0.0", 3,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", null, "")
        val resolver = context.contentResolver
        val uri = saveDebugApk(context, release, { it.writeText("abc") }, {})
        try {
            assertArrayEquals("abc".toByteArray(), resolver.openInputStream(uri)!!.use { it.readBytes() })
        } finally {
            resolver.delete(uri, null, null)
        }
        try {
            val unexpected = saveDebugApk(context, release, { it.writeText("bad") }, {})
            resolver.delete(unexpected, null, null)
            error("Digest mismatch was accepted")
        } catch (_: IllegalArgumentException) {
            // 校验不符时拒绝发布。
        }
    }

    @Test fun onlyDebugSubpageChecksOnFirstVisitAndKeepsResultOnReturn() {
        val state = mutableStateOf(DebugCheck())
        val firstDraw = mutableStateOf(true)
        var checks = 0
        var downloads = 0
        compose.setContent {
            ModelAtlasTheme {
                UpdateHost(firstDraw) {
                    ModelAtlasScaffold(debugContent = { _, back, _, _ ->
                        DebugScreen(
                            DebugUiState(), DebugDeviceInfo("0.1.2-debug", 1, "app.debug", true, "Google", "Pixel", "17", 37),
                            {}, {}, back, update = state.value, onCheckUpdate = {
                                checks++
                                state.value = DebugCheck(checking = true)
                            }, onDownloadUpdate = {
                                downloads++
                                state.value = state.value.copy(download = DebugDownload.Downloading, bytes = 500)
                            }, onCancelDownload = {
                                state.value = state.value.copy(download = DebugDownload.Idle)
                            },
                        )
                    }) { _, _, _ -> }
                }
            }
        }
        compose.onNodeWithTag("nav-settings").performClick()
        compose.onNodeWithTag("settings-content").performScrollToNode(hasTestTag("settings-debug"))
        compose.onNodeWithTag("settings-update").assertDoesNotExist()
        compose.onNodeWithTag("settings-debug").performClick()
        compose.onNodeWithTag("debug-content").performScrollToNode(hasTestTag("debug-update-entry"))
        compose.runOnIdle { assertEquals(0, checks) }
        compose.onNodeWithTag("debug-update-entry").performClick()
        val retry = compose.onNodeWithTag("debug-update-check")
        retry.assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(1, checks)
            state.value = DebugCheck(checkedAt = Instant.EPOCH, error = R.string.update_service_error, detail = "HTTP 503")
        }
        compose.onNodeWithText("HTTP 503").assertExists()
        val download = compose.onNodeWithTag("debug-update-download")
        download.assertDoesNotExist()
        retry.performClick()
        val release = AppRelease(3, "0.1.2", 1000, "a".repeat(64), null, "")
        compose.runOnIdle {
            assertEquals(2, checks)
            state.value = DebugCheck("0.1.2-debug", checkedAt = Instant.EPOCH, release = release)
        }
        compose.onNodeWithText("GitHub Pages", substring = true).assertExists()
        compose.onNodeWithText("0.1.2-debug", substring = true).assertExists()
        download.performScrollTo().performClick()
        retry.assertIsNotEnabled()
        compose.onNodeWithTag("debug-update-cancel").performScrollTo().performClick()
        download.performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(2, downloads)
            state.value = state.value.copy(download = DebugDownload.Saved)
        }
        download.assertDoesNotExist()
        retry.assertIsEnabled()
        compose.runOnIdle {
            state.value = state.value.copy(release = release.copy(published = Instant.EPOCH.toString(), notes = "Release notes test"))
        }
        compose.onNodeWithText("Release notes test").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("update-primary").assertDoesNotExist()
        pressBack()
        retry.assertDoesNotExist()
        compose.onNodeWithTag("debug-update-entry").assertIsDisplayed().performClick()
        compose.onNodeWithText("Release notes test").assertExists()
        compose.runOnIdle { assertEquals(2, checks) }
        compose.onNode(hasContentDescription("返回") or hasContentDescription("Back")).performClick()
        retry.assertDoesNotExist()
        compose.onNodeWithTag("debug-screen").assertIsDisplayed()
    }
}
