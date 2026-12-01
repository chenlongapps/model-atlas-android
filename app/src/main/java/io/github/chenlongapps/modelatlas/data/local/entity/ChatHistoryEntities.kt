package io.github.chenlongapps.modelatlas.data.local.entity

import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "chat_sessions",
    indices = [Index(value = ["pinned", "updatedAtEpochMillis"])],
)
internal data class ChatSessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val updatedAtEpochMillis: Long,
    val pinned: Boolean,
    val input: String,
    val scrollIndex: Int,
    val scrollOffset: Int,
    val followLatest: Boolean,
)

@Entity(
    tableName = "chat_turns",
    primaryKeys = ["sessionId", "id"],
    foreignKeys = [ForeignKey(
        entity = ChatSessionEntity::class,
        parentColumns = ["id"],
        childColumns = ["sessionId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
internal data class ChatTurnEntity(
    val sessionId: String,
    val id: Long,
    val user: String,
    val reply: String,
    val requestMessages: String?,
)

@Entity(
    tableName = "chat_active_session",
    indices = [Index("sessionId")],
    foreignKeys = [ForeignKey(
        entity = ChatSessionEntity::class,
        parentColumns = ["id"],
        childColumns = ["sessionId"],
        onDelete = ForeignKey.SET_NULL,
    )],
)
internal data class ChatActiveSessionEntity(
    val sessionId: String?,
    @PrimaryKey val id: Int = 1,
)
