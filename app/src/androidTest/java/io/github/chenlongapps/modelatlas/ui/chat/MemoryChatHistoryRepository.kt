package io.github.chenlongapps.modelatlas.ui.chat

import io.github.chenlongapps.modelatlas.ai.history.ChatHistoryRepository
import io.github.chenlongapps.modelatlas.ai.history.ChatHistoryTurn
import io.github.chenlongapps.modelatlas.ai.history.ChatScrollPosition
import io.github.chenlongapps.modelatlas.ai.history.ChatSession
import io.github.chenlongapps.modelatlas.ai.history.ChatSessionSummary
import kotlinx.coroutines.flow.MutableStateFlow

internal class MemoryChatHistoryRepository : ChatHistoryRepository {
    private val sessions = mutableMapOf<String, ChatSession>()
    private val summaries = MutableStateFlow<List<ChatSessionSummary>>(emptyList())
    private var selected: String? = null

    override fun observeSessions() = summaries
    override suspend fun restore() = sessions[selected]
    override suspend fun select(id: String?): ChatSession? {
        selected = id
        return restore()
    }

    override suspend fun create(session: ChatSessionSummary, turn: ChatHistoryTurn, input: String, scroll: ChatScrollPosition) {
        sessions[session.id] = ChatSession(session.id, input, scroll, listOf(turn))
        summaries.value += session
        selected = session.id
    }

    override suspend fun appendTurn(
        sessionId: String, turn: ChatHistoryTurn, input: String, scroll: ChatScrollPosition, updatedAtEpochMillis: Long,
    ) {
        val session = sessions.getValue(sessionId)
        sessions[sessionId] = session.copy(input = input, scroll = scroll, turns = session.turns + turn)
        updateSummary(sessionId) { it.copy(updatedAtEpochMillis = updatedAtEpochMillis) }
    }

    override suspend fun checkpointTurn(sessionId: String, turn: ChatHistoryTurn, updatedAtEpochMillis: Long) {
        val session = sessions.getValue(sessionId)
        sessions[sessionId] = session.copy(turns = session.turns.map { if (it.id == turn.id) turn else it })
        updateSummary(sessionId) { it.copy(updatedAtEpochMillis = updatedAtEpochMillis) }
    }

    override suspend fun saveView(sessionId: String, input: String, scroll: ChatScrollPosition) {
        sessions[sessionId] = sessions.getValue(sessionId).copy(input = input, scroll = scroll)
    }

    override suspend fun rename(sessionId: String, title: String) = updateSummary(sessionId) { it.copy(title = title) }
    override suspend fun setPinned(sessionId: String, pinned: Boolean) = updateSummary(sessionId) { it.copy(pinned = pinned) }
    override suspend fun delete(sessionId: String) {
        sessions.remove(sessionId)
        summaries.value = summaries.value.filterNot { it.id == sessionId }
        if (selected == sessionId) selected = null
    }

    private fun updateSummary(id: String, transform: (ChatSessionSummary) -> ChatSessionSummary) {
        summaries.value = summaries.value.map { if (it.id == id) transform(it) else it }
    }
}
