package io.github.chenlongapps.modelatlas.ai.history

import androidx.room3.withWriteTransaction
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.chenlongapps.modelatlas.data.local.CatalogDatabase
import io.github.chenlongapps.modelatlas.data.local.ChatSessionRecord
import io.github.chenlongapps.modelatlas.data.local.entity.ChatActiveSessionEntity
import io.github.chenlongapps.modelatlas.data.local.entity.ChatSessionEntity
import io.github.chenlongapps.modelatlas.data.local.entity.ChatTurnEntity
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Module
@InstallIn(SingletonComponent::class)
internal abstract class ChatHistoryModule {
    @Binds
    abstract fun repository(repository: RoomChatHistoryRepository): ChatHistoryRepository
}

internal class RoomChatHistoryRepository @Inject constructor(
    private val database: CatalogDatabase,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
) : ChatHistoryRepository {
    private val dao = database.chatHistoryDao()

    override fun observeSessions() = dao.observeSessions().map { rows ->
        rows.map { ChatSessionSummary(it.id, it.title, it.updatedAtEpochMillis, it.pinned) }
    }.distinctUntilChanged()

    override suspend fun restore(): ChatSession? = withContext(dispatcher) { dao.restore()?.toSession() }

    override suspend fun select(id: String?): ChatSession? = database.withWriteTransaction {
        val session = id?.let { checkNotNull(dao.read(it)) { "Chat session is unavailable" }.toSession() }
        dao.setActiveSession(ChatActiveSessionEntity(id))
        session
    }

    override suspend fun create(session: ChatSessionSummary, turn: ChatHistoryTurn, input: String, scroll: ChatScrollPosition) {
        withContext(dispatcher) {
            val row = ChatSessionEntity(
                session.id, session.title, session.updatedAtEpochMillis, session.pinned, input,
                scroll.index, scroll.offset, scroll.followLatest,
            )
            dao.create(row, turn.toEntity(session.id))
        }
    }

    override suspend fun appendTurn(
        sessionId: String, turn: ChatHistoryTurn, input: String, scroll: ChatScrollPosition, updatedAtEpochMillis: Long,
    ) {
        withContext(dispatcher) {
            dao.appendTurn(turn.toEntity(sessionId), input, scroll.index, scroll.offset, scroll.followLatest, updatedAtEpochMillis)
        }
    }

    override suspend fun checkpointTurn(sessionId: String, turn: ChatHistoryTurn, updatedAtEpochMillis: Long) {
        withContext(dispatcher) { dao.checkpointTurn(turn.toEntity(sessionId), updatedAtEpochMillis) }
    }

    override suspend fun saveView(sessionId: String, input: String, scroll: ChatScrollPosition) =
        dao.saveView(sessionId, input, scroll.index, scroll.offset, scroll.followLatest)

    override suspend fun rename(sessionId: String, title: String) = dao.rename(sessionId, title)

    override suspend fun setPinned(sessionId: String, pinned: Boolean) = dao.setPinned(sessionId, pinned)

    override suspend fun delete(sessionId: String) = dao.delete(sessionId)
}

private fun ChatSessionRecord.toSession(): ChatSession = ChatSession(
    id,
    input,
    ChatScrollPosition(scrollIndex, scrollOffset, followLatest),
    turns.map { ChatHistoryTurn(it.id, it.user, decodeReply(it.reply), it.requestMessages?.let(::decodeExchange)) },
)

private fun ChatHistoryTurn.toEntity(sessionId: String) = ChatTurnEntity(
    sessionId, id, user, encodeReply(reply), exchange?.let(::encodeExchange),
)
