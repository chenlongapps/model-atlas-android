package io.github.chenlongapps.modelatlas.ui.chat

import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import io.github.chenlongapps.modelatlas.ai.ChatToolActivity
import io.github.chenlongapps.modelatlas.ai.ChatToolStatus
import io.github.chenlongapps.modelatlas.ai.history.ChatScrollPosition
import io.github.chenlongapps.modelatlas.ai.history.ChatSessionSummary
import io.github.chenlongapps.modelatlas.ai.history.decodeReply
import io.github.chenlongapps.modelatlas.ai.history.encodeReply
import io.github.chenlongapps.modelatlas.ai.tools.ToolInvocation
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ChatHistoryScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before fun matchProductionInsets() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.enableEdgeToEdge()
            @Suppress("DEPRECATION")
            activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    @Test fun groupedHistoryFiltersHighlightsAndRestoresReasoning() {
        val today = LocalDate.now()
        var state by mutableStateOf(ChatUiState(
            conversationId = "current",
            history = listOf(
                session("old", "Earlier question", today.minusDays(20)),
                session("yesterday", "Previous question", today.minusDays(1)),
                session("current", "Current question", today),
                session("pinned", "Important question", today.minusDays(30), pinned = true),
            ),
        ))
        val tool = ChatToolActivity("search", ToolInvocation("search_models"), ChatToolStatus.SUCCEEDED, count = 2)
        val reply = ChatReply(
            blocks = listOf(
                ChatContentBlock.Reasoning("Restored reasoning"),
                tool,
                ChatContentBlock.Markdown("Restored answer"),
                tool.copy(callId = "later"),
            ),
            status = ChatReplyStatus.COMPLETE,
        )
        val restored = ChatTurn(1, "Previous question").also { it.update(decodeReply(encodeReply(reply))) }
        compose.setContent {
            ModelAtlasTheme(darkTheme = true, dynamicColor = false) {
                ChatScreen(state, onSelectConversation = { id ->
                    state = state.copy(conversationId = id, conversationKey = 1, turns = listOf(restored))
                })
            }
        }
        openHistory()
        compose.onNodeWithText(label(R.string.chat_history_pinned)).assertIsDisplayed()
        row("current").assertIsSelected()
        val topPinned = row("pinned").fetchSemanticsNode().boundsInWindow.top
        val topCurrent = row("current").fetchSemanticsNode().boundsInWindow.top
        assertTrue(topPinned < topCurrent)
        compose.onNodeWithTag("chat-history-search").performTextInput("previous")
        row("current").assertDoesNotExist()
        compose.onNodeWithText(label(R.string.chat_history_yesterday)).assertIsDisplayed()
        row("yesterday").performClick()
        compose.onNodeWithTag("chat-history-sheet").assertDoesNotExist()
        assertEquals("yesterday", state.conversationId)
        compose.onNodeWithText("Restored answer").assertIsDisplayed()
        compose.onNodeWithText("Restored reasoning").assertDoesNotExist()
        compose.onNodeWithTag("chat-process-1-3").assertIsDisplayed()
        compose.onNodeWithTag("chat-tool-group-1-1").assertDoesNotExist()
        compose.onNodeWithTag("chat-process-1-0").performClick()
        compose.onNodeWithTag("chat-tool-group-1-1").assertIsDisplayed()
        compose.onNodeWithTag("chat-tool-group-1-3").assertDoesNotExist()
        compose.onNodeWithTag("chat-reasoning-1-0").performClick()
        compose.onNodeWithText("Restored reasoning").assertIsDisplayed()
    }

    @Test fun rowActionsRenamePinAndConfirmDelete() {
        var state by mutableStateOf(ChatUiState(
            history = listOf(session("history", "Conversation to edit", LocalDate.now())),
        ))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ChatScreen(
                    state,
                    onRenameConversation = { id, title ->
                        state = state.copy(history = state.history.map { if (it.id == id) it.copy(title = title) else it })
                    },
                    onPinConversation = { id, pinned ->
                        state = state.copy(history = state.history.map { if (it.id == id) it.copy(pinned = pinned) else it })
                    },
                    onDeleteConversation = { id -> state = state.copy(history = state.history.filterNot { it.id == id }) },
                )
            }
        }
        openHistory()
        row("history").performTouchInput { longClick() }
        compose.onNodeWithText(label(R.string.chat_history_rename)).performClick()
        compose.onNodeWithTag("chat-history-name").performTextReplacement("Renamed conversation")
        compose.onNodeWithText(label(R.string.chat_history_save)).performClick()
        compose.onNodeWithText("Renamed conversation").assertIsDisplayed()
        row("history").performTouchInput { longClick() }
        compose.onNodeWithText(label(R.string.chat_history_pin)).performClick()
        compose.onNodeWithText(label(R.string.chat_history_pinned)).assertIsDisplayed()
        row("history").performTouchInput { longClick() }
        compose.onNodeWithText(label(R.string.chat_history_delete)).performClick()
        compose.onNodeWithText(label(R.string.chat_history_delete_confirm)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.chat_config_cancel)).performClick()
        row("history").assertIsDisplayed()
        row("history").performTouchInput { longClick() }
        compose.onNodeWithText(label(R.string.chat_history_delete)).performClick()
        compose.onNodeWithText(label(R.string.chat_history_delete)).performClick()
        row("history").assertDoesNotExist()
        compose.onNodeWithText(label(R.string.chat_history_empty)).assertIsDisplayed()
    }

    @Test fun sheetPeeksExpandsAndDismissesOutsideWithBackOrBySwiping() {
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) { ChatScreen(ChatUiState()) }
        }
        openHistory()
        val sheet = compose.onNodeWithTag("chat-history-sheet")
        val scrim = compose.onNodeWithTag("chat-history-scrim")
        val viewport = scrim.fetchSemanticsNode().boundsInWindow
        val peek = sheet.fetchSemanticsNode().boundsInWindow
        assertEquals(viewport.top + viewport.height * .2f, peek.top, 2f)
        compose.onNodeWithTag("chat-history-list").performTouchInput { swipeUp() }
        assertEquals(viewport.top, sheet.fetchSemanticsNode().boundsInWindow.top, 2f)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil { compose.onAllNodesWithTag("chat-history-sheet").fetchSemanticsNodes().isEmpty() }
        openHistory()
        scrim.performTouchInput { click(Offset(center.x, height * .1f)) }
        sheet.assertDoesNotExist()
        openHistory()
        compose.onNodeWithTag("chat-history-list").performTouchInput { swipeDown() }
        sheet.assertDoesNotExist()
    }

    @Test fun searchStaysAboveImeAndBackThenClosesSheet() {
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) { ChatScreen(ChatUiState()) }
        }
        openHistory()
        val search = compose.onNodeWithTag("chat-history-search")
        val dialog = (search.fetchSemanticsNode().root as ViewRootForTest).view
        search.performClick()
        fun imeVisible() = ViewCompat.getRootWindowInsets(dialog)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        compose.waitUntil(5_000) { imeVisible() }
        val ime = ViewCompat.getRootWindowInsets(dialog)!!.getInsets(WindowInsetsCompat.Type.ime())
        assertTrue(search.assertIsDisplayed().fetchSemanticsNode().boundsInWindow.bottom <= dialog.rootView.height - ime.bottom + 1)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { !imeVisible() }
        search.assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil { compose.onAllNodesWithTag("chat-history-sheet").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun switchingConversationUsesItsSavedReadingAnchor() {
        val session = session("saved", "Saved reading position", LocalDate.now())
        var state by mutableStateOf(ChatUiState(history = listOf(session)))
        var position: ChatScrollPosition? = null
        val saved = ChatScrollPosition(index = 4, offset = 20, followLatest = false)
        val turns = List(20) { index ->
            ChatTurn(index.toLong(), "Question $index").also { it.update(ChatReply("Answer $index", ChatReplyStatus.COMPLETE)) }
        }
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ChatScreen(
                    state,
                    onSelectConversation = {
                        state = state.copy(conversationId = it, conversationKey = 1, turns = turns, scroll = saved)
                    },
                    onSaveScroll = { key, scroll -> if (key == 1L) position = scroll },
                )
            }
        }
        openHistory()
        row(session.id).performClick()
        compose.onNodeWithTag("chat-history-sheet").assertDoesNotExist()
        compose.onNodeWithTag("chat-turn-4").assertIsDisplayed()
        compose.runOnIdle { assertEquals(saved, position) }
    }

    private fun openHistory() {
        compose.onNodeWithTag("chat-history").performClick()
        compose.onNodeWithTag("chat-history-search").assertIsDisplayed()
    }

    private fun row(id: String) = compose.onNodeWithTag("chat-history-session-$id")

    private fun label(id: Int) = compose.activity.getString(id)

    private fun session(id: String, title: String, date: LocalDate, pinned: Boolean = false) =
        ChatSessionSummary(id, title, date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), pinned)
}
