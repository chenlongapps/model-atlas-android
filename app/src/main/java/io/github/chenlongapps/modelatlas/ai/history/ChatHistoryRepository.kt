package io.github.chenlongapps.modelatlas.ai.history

import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatExchange
import kotlinx.coroutines.flow.Flow

internal data class ChatSessionSummary(
    val id: String,
    val title: String,
    val updatedAtEpochMillis: Long,
    val pinned: Boolean = false,
)

internal data class ChatScrollPosition(
    val index: Int = 0,
    val offset: Int = 0,
    val followLatest: Boolean = true,
)

internal data class ChatSession(
    val id: String,
    val input: String,
    val scroll: ChatScrollPosition,
    val turns: List<ChatHistoryTurn>,
)

internal data class ChatHistoryTurn(
    val id: Long,
    val user: String,
    val reply: ChatReply,
    val exchange: ChatExchange? = null,
)

internal interface ChatHistoryRepository {
    fun observeSessions(): Flow<List<ChatSessionSummary>>
    suspend fun restore(): ChatSession?
    suspend fun select(id: String?): ChatSession?
    suspend fun create(session: ChatSessionSummary, turn: ChatHistoryTurn, input: String, scroll: ChatScrollPosition)
    suspend fun appendTurn(
        sessionId: String, turn: ChatHistoryTurn, input: String, scroll: ChatScrollPosition, updatedAtEpochMillis: Long,
    )
    suspend fun checkpointTurn(sessionId: String, turn: ChatHistoryTurn, updatedAtEpochMillis: Long)
    suspend fun saveView(sessionId: String, input: String, scroll: ChatScrollPosition)
    suspend fun rename(sessionId: String, title: String)
    suspend fun setPinned(sessionId: String, pinned: Boolean)
    suspend fun delete(sessionId: String)
}
