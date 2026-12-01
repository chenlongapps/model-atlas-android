package io.github.chenlongapps.modelatlas.data.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import io.github.chenlongapps.modelatlas.data.local.entity.ChatActiveSessionEntity
import io.github.chenlongapps.modelatlas.data.local.entity.ChatSessionEntity
import io.github.chenlongapps.modelatlas.data.local.entity.ChatTurnEntity
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.Flow

internal data class ChatSessionRow(val id: String, val title: String, val updatedAtEpochMillis: Long, val pinned: Boolean)
internal data class ChatSessionRecord(
    val id: String,
    val input: String,
    val scrollIndex: Int,
    val scrollOffset: Int,
    val followLatest: Boolean,
    val turns: List<ChatTurnEntity>,
)

internal data class ChatSessionViewRow(
    val id: String,
    val input: String?,
    val scrollIndex: Int,
    val scrollOffset: Int,
    val followLatest: Boolean,
)

internal data class ChatTurnRow(
    val id: Long,
    val user: String?,
    val reply: String?,
    val requestMessages: String?,
    val hasRequestMessages: Boolean,
)

private const val ChatFieldChunkBytes = 256 * 1024

@Dao
internal abstract class ChatHistoryDao {
    @Query("SELECT id, title, updatedAtEpochMillis, pinned FROM chat_sessions ORDER BY pinned DESC, updatedAtEpochMillis DESC, id")
    abstract fun observeSessions(): Flow<List<ChatSessionRow>>

    @Query("SELECT sessionId FROM chat_active_session WHERE id = 1")
    protected abstract suspend fun activeSessionId(): String?

    // AndroidSQLiteDriver 通过有限的 CursorWindow 读取。常规行直接返回，大字段使用小块单独读取。
    @Query(
        """
        SELECT id, scrollIndex, scrollOffset, followLatest,
            CASE WHEN length(CAST(input AS BLOB)) <= $ChatFieldChunkBytes THEN input END AS input
        FROM chat_sessions WHERE id = :id
        """,
    )
    protected abstract suspend fun readSession(id: String): ChatSessionViewRow?

    @Query(
        """
        SELECT id,
            CASE WHEN length(CAST(user AS BLOB)) <= $ChatFieldChunkBytes THEN user END AS user,
            CASE WHEN length(CAST(reply AS BLOB)) <= $ChatFieldChunkBytes THEN reply END AS reply,
            CASE WHEN length(CAST(requestMessages AS BLOB)) <= $ChatFieldChunkBytes THEN requestMessages END AS requestMessages,
            requestMessages IS NOT NULL AS hasRequestMessages
        FROM chat_turns WHERE sessionId = :id ORDER BY id
        """,
    )
    protected abstract suspend fun readTurns(id: String): List<ChatTurnRow>

    @Query("SELECT substr(CAST(input AS BLOB), :start, $ChatFieldChunkBytes) FROM chat_sessions WHERE id = :id")
    protected abstract suspend fun readInputChunk(id: String, start: Long): ByteArray

    @Query(
        """
        SELECT substr(CAST(CASE :field
            WHEN 'user' THEN user WHEN 'reply' THEN reply WHEN 'requestMessages' THEN requestMessages END
            AS BLOB), :start, $ChatFieldChunkBytes)
        FROM chat_turns WHERE sessionId = :id AND id = :turnId
        """,
    )
    protected abstract suspend fun readTurnChunk(id: String, turnId: Long, field: String, start: Long): ByteArray

    @Insert
    protected abstract suspend fun insertSession(session: ChatSessionEntity)

    @Upsert
    abstract suspend fun setActiveSession(active: ChatActiveSessionEntity)

    @Insert
    protected abstract suspend fun insertTurn(turn: ChatTurnEntity)

    @Query(
        """
        UPDATE chat_turns SET reply = :reply, requestMessages = :requestMessages
        WHERE sessionId = :sessionId AND id = :turnId
        """,
    )
    protected abstract suspend fun updateTurn(
        sessionId: String, turnId: Long, reply: String, requestMessages: String?,
    ): Int

    @Query("UPDATE chat_sessions SET updatedAtEpochMillis = :now WHERE id = :id AND updatedAtEpochMillis < :now")
    protected abstract suspend fun touch(id: String, now: Long)

    @Query(
        """
        UPDATE chat_sessions SET input = :input, scrollIndex = :index, scrollOffset = :offset, followLatest = :followLatest
        WHERE id = :id
        """,
    )
    abstract suspend fun saveView(id: String, input: String, index: Int, offset: Int, followLatest: Boolean)

    @Query("UPDATE chat_sessions SET title = :title WHERE id = :id")
    abstract suspend fun rename(id: String, title: String)

    @Query("UPDATE chat_sessions SET pinned = :pinned WHERE id = :id")
    abstract suspend fun setPinned(id: String, pinned: Boolean)

    @Query("DELETE FROM chat_sessions WHERE id = :id")
    abstract suspend fun delete(id: String)

    @Transaction
    open suspend fun restore(): ChatSessionRecord? = activeSessionId()?.let { read(it) }

    /** 调用方在事务内读取会话和消息。 */
    suspend fun read(id: String): ChatSessionRecord? {
        val session = readSession(id) ?: return null
        val input = session.input ?: readLargeText { start -> readInputChunk(id, start) }
        val turns = readTurns(id).map { row ->
            suspend fun readField(field: String) = readLargeText { start -> readTurnChunk(id, row.id, field, start) }
            ChatTurnEntity(
                sessionId = id,
                id = row.id,
                user = row.user ?: readField("user"),
                reply = row.reply ?: readField("reply"),
                requestMessages = if (row.hasRequestMessages) row.requestMessages ?: readField("requestMessages") else null,
            )
        }
        return ChatSessionRecord(session.id, input, session.scrollIndex, session.scrollOffset, session.followLatest, turns)
    }

    @Transaction
    open suspend fun create(session: ChatSessionEntity, turn: ChatTurnEntity) {
        require(turn.sessionId == session.id)
        insertSession(session)
        insertTurn(turn)
        setActiveSession(ChatActiveSessionEntity(session.id))
    }

    @Transaction
    open suspend fun appendTurn(turn: ChatTurnEntity, input: String, index: Int, offset: Int, followLatest: Boolean, now: Long) {
        insertTurn(turn)
        saveView(turn.sessionId, input, index, offset, followLatest)
        touch(turn.sessionId, now)
    }

    @Transaction
    open suspend fun checkpointTurn(turn: ChatTurnEntity, now: Long) {
        if (updateTurn(turn.sessionId, turn.id, turn.reply, turn.requestMessages) > 0) touch(turn.sessionId, now)
    }
}

private suspend fun readLargeText(chunk: suspend (Long) -> ByteArray): String {
    val bytes = ByteArrayOutputStream()
    var start = 1L
    do {
        val next = chunk(start)
        bytes.write(next)
        start += next.size
    } while (next.size == ChatFieldChunkBytes)
    // 合并后再解码，保留跨分块的 UTF-8 字符。
    return bytes.toString(Charsets.UTF_8.name())
}
