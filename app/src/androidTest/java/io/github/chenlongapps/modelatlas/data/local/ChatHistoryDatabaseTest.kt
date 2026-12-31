package io.github.chenlongapps.modelatlas.data.local

import androidx.room3.Room
import androidx.room3.withReadTransaction
import androidx.room3.withWriteTransaction
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmResponseContext
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.history.ChatHistoryTurn
import io.github.chenlongapps.modelatlas.ai.history.ChatScrollPosition
import io.github.chenlongapps.modelatlas.ai.history.ChatSessionSummary
import io.github.chenlongapps.modelatlas.ai.history.RoomChatHistoryRepository
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatExchange
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatHistoryDatabaseTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun migratesCatalogAndFavoritesFromExportedV1ThenRestoresHistoryFromDisk() = runBlocking {
        val name = "history-migration-${UUID.randomUUID()}.db"
        try {
            createV1Catalog(name)
            val card = ChatContentBlock.Data(AssistantDataComponent.ModelList(listOf(ModelSummary("lab/model", "At send time"))))
            val first = ChatHistoryTurn(1, "Find a model", ChatReply(listOf(card), ChatReplyStatus.STREAMING))
            val scroll = ChatScrollPosition(2, 34, false)
            withDatabase(open(name)) { database ->
                assertEquals("From v1", database.catalogDao().readCatalog().models.single().name)
                assertEquals(172L, database.favoriteDao().observeFavorite("lab/model").first()?.favoritedAtEpochMillis)
                val history = RoomChatHistoryRepository(database, Dispatchers.IO)
                assertNull(history.restore())
                history.create(ChatSessionSummary("a", "Find a model", 200L), first, "Draft", scroll)
                // 历史卡片不依赖目录中的当前模型或外键。
                database.catalogDao().replaceCatalog(CatalogSnapshot(emptyList(), emptyList(), emptyList()))
            }
            withDatabase(open(name)) { database ->
                val history = RoomChatHistoryRepository(database, Dispatchers.IO)
                val session = requireNotNull(history.restore())
                assertEquals("a", session.id)
                assertEquals("Draft", session.input)
                assertEquals(scroll, session.scroll)
                val turn = session.turns.single()
                assertEquals(first.copy(reply = first.reply.copy(status = ChatReplyStatus.STOPPED)), turn)
                assertEquals(172L, database.favoriteDao().observeFavorite("lab/model").first()?.favoritedAtEpochMillis)
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun reopensOrderedNativeProtocolHistoryFromDisk() = runBlocking {
        val name = "native-history-${UUID.randomUUID()}.db"
        val native = listOf(
            LlmProtocol.ANTHROPIC_MESSAGES to """[
                {"type":"thinking","thinking":"","signature":"sig"},
                {"type":"redacted_thinking","data":"hidden"},
                {"type":"text","text":"Answer"}
            ]""",
            LlmProtocol.GEMINI_GENERATE_CONTENT to """[
                {"text":"visible thought","thought":true},
                {"text":"Answer"},
                {"text":"","thoughtSignature":"sig"}
            ]""",
        )
        val turns = native.mapIndexed { index, (protocol, parts) ->
            ChatHistoryTurn(
                id = index + 1L, user = "Question", reply = ChatReply("Answer", ChatReplyStatus.COMPLETE),
                exchange = ChatExchange(listOf(
                    LlmMessage(LlmRole.USER, "Question"),
                    LlmMessage(LlmRole.ASSISTANT, "Answer", responseContext =
                        LlmResponseContext(protocol, "test-scope", Json.parseToJsonElement(parts).jsonArray)),
                )),
            )
        }
        try {
            withDatabase(open(name)) { database ->
                val history = RoomChatHistoryRepository(database, Dispatchers.IO)
                history.create(ChatSessionSummary("native", "Question", 1), turns.first(), "", ChatScrollPosition())
                history.appendTurn("native", turns.last(), "", ChatScrollPosition(), 2)
            }
            withDatabase(open(name)) { database ->
                val history = RoomChatHistoryRepository(database, Dispatchers.IO)
                assertEquals(turns, requireNotNull(history.restore()).turns)
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun selectionDraftOrderingAndLateWritesStayBoundToTheirOwnSession() = runBlocking {
        withDatabase(inMemory()) { database ->
            val history = RoomChatHistoryRepository(database, Dispatchers.IO)
            val initial = ChatHistoryTurn(1, "First", ChatReply())
            val scroll = ChatScrollPosition(3, 24, false)
            history.create(ChatSessionSummary("a", "First", 10L), initial, "", ChatScrollPosition())
            history.appendTurn("a", initial.copy(id = 2, user = "Second"), "", ChatScrollPosition(), 20L)
            history.saveView("a", "Draft", scroll)
            history.create(ChatSessionSummary("b", "Other", 30L), initial.copy(user = "Other"), "", ChatScrollPosition())
            assertEquals(listOf("b", "a"), history.observeSessions().first().map { it.id })
            history.rename("a", "Renamed")
            history.setPinned("a", true)
            assertEquals(
                listOf(ChatSessionSummary("a", "Renamed", 20L, pinned = true), ChatSessionSummary("b", "Other", 30L)),
                history.observeSessions().first(),
            )

            val selected = requireNotNull(history.select("a"))
            assertEquals(listOf("First", "Second"), selected.turns.map { it.user })
            assertEquals("Draft", selected.input)
            assertEquals(scroll, selected.scroll)
            assertEquals(selected, history.restore())
            history.delete("a")
            history.checkpointTurn("a", initial.copy(reply = ChatReply("Late", ChatReplyStatus.COMPLETE)), 90L)
            history.saveView("a", "Late", scroll)
            assertNull(history.restore())
            val rows = database.withReadTransaction {
                usePrepared("SELECT COUNT(*) FROM chat_turns WHERE sessionId = 'a'") { statement ->
                    assertTrue(statement.step())
                    statement.getInt(0)
                }
            }
            assertEquals(0, rows)
            assertEquals("Other", history.select("b")?.turns?.single()?.user)
            assertNull(history.select(null))
            assertEquals("b", history.observeSessions().first().single().id)
        }
    }

    @Test fun invalidSelectionLeavesTheDurableActiveSessionUnchanged() = runBlocking {
        withDatabase(inMemory()) { database ->
            val history = RoomChatHistoryRepository(database, Dispatchers.IO)
            val first = ChatHistoryTurn(1, "First", ChatReply("Answer", ChatReplyStatus.COMPLETE))
            val scroll = ChatScrollPosition()
            history.create(ChatSessionSummary("broken", "Broken", 10L), first, "", scroll)
            history.create(ChatSessionSummary("active", "Active", 20L), first, "", scroll)
            database.withWriteTransaction {
                usePrepared("UPDATE chat_turns SET reply = 'invalid JSON' WHERE sessionId = 'broken'") { it.step() }
                usePrepared("UPDATE chat_turns SET requestMessages = 'invalid JSON' WHERE sessionId = 'active'") { it.step() }
            }
            assertTrue(runCatching { history.select("missing") }.isFailure)
            assertTrue(runCatching { history.select("broken") }.isFailure)
            val restored = requireNotNull(history.restore())
            assertEquals("active", restored.id)
            assertEquals(first, restored.turns.single())
        }
    }

    @Test fun restoresTextFieldsLargerThanAnAndroidCursorWindowWithoutSplittingUnicode() = runBlocking {
        withDatabase(inMemory()) { database ->
            val history = RoomChatHistoryRepository(database, Dispatchers.IO)
            val text = "模".repeat(720_000) + "型"
            val turn = ChatHistoryTurn(
                id = 1,
                user = text,
                reply = ChatReply(text, ChatReplyStatus.COMPLETE),
                exchange = ChatExchange(listOf(LlmMessage(LlmRole.USER, text), LlmMessage(LlmRole.ASSISTANT, "Done"))),
            )
            history.create(ChatSessionSummary("large", "Large chat", 1), turn, text, ChatScrollPosition())
            val session = requireNotNull(history.restore())
            assertTrue("Large UTF-8 draft must round-trip", session.input == text)
            assertTrue("Large UTF-8 turn and request projection must round-trip", session.turns.single() == turn)
        }
    }

    private fun open(name: String): CatalogDatabase = Room.databaseBuilder<CatalogDatabase>(context, name)
        .setDriver(AndroidSQLiteDriver()).addMigrations(CatalogMigration1To2, CatalogMigration2To3, CatalogMigration3To4).build()

    private fun inMemory(): CatalogDatabase =
        Room.inMemoryDatabaseBuilder<CatalogDatabase>(context).setDriver(AndroidSQLiteDriver()).build()

    private inline fun withDatabase(database: CatalogDatabase, block: (CatalogDatabase) -> Unit) {
        try {
            block(database)
        } finally {
            database.close()
        }
    }

    private fun createV1Catalog(name: String) {
        val schemaPath = "${CatalogDatabase::class.java.name}/1.json"
        val schema = instrumentation.context.assets.open(schemaPath).bufferedReader().use {
            JSONObject(it.readText()).getJSONObject("database")
        }
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        AndroidSQLiteDriver().open(file.path).use { connection ->
            val entities = schema.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                connection.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices")
                if (indices != null) {
                    for (i in 0 until indices.length()) {
                        connection.execSQL(indices.getJSONObject(i).getString("createSql").replace("\${TABLE_NAME}", table))
                    }
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (index in 0 until setup.length()) connection.execSQL(setup.getString(index))
            connection.execSQL("PRAGMA user_version=1")
            connection.execSQL(
                "INSERT INTO models (id, remoteId, name, fetchedAtEpochMillis, source) " +
                    "VALUES ('lab/model', 'model', 'From v1', 100, 'model-atlas-data')",
            )
            connection.execSQL(
                "INSERT INTO favorites (modelId, name, lab, favoritedAtEpochMillis) VALUES ('lab/model', 'From v1', 'lab', 172)",
            )
        }
    }
}
