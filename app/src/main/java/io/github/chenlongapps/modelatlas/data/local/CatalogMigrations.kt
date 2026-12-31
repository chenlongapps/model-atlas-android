package io.github.chenlongapps.modelatlas.data.local

import androidx.room3.migration.Migration
import androidx.sqlite.execSQL

internal val CatalogMigration3To4 = Migration(3, 4) { connection ->
    connection.execSQL("ALTER TABLE models ADD COLUMN labDisplayName TEXT")
    connection.execSQL("ALTER TABLE favorites ADD COLUMN labDisplayName TEXT")
}

internal val CatalogMigration2To3 = Migration(2, 3) { connection ->
    connection.execSQL("ALTER TABLE benchmark_scores ADD COLUMN costUnit TEXT")
    connection.execSQL("ALTER TABLE benchmark_scores ADD COLUMN costSource TEXT")
}

internal val CatalogMigration1To2 = Migration(1, 2) { connection ->
    connection.execSQL(
        """
        CREATE TABLE IF NOT EXISTS chat_sessions (
            id TEXT NOT NULL PRIMARY KEY,
            title TEXT NOT NULL,
            updatedAtEpochMillis INTEGER NOT NULL,
            pinned INTEGER NOT NULL,
            input TEXT NOT NULL,
            scrollIndex INTEGER NOT NULL,
            scrollOffset INTEGER NOT NULL,
            followLatest INTEGER NOT NULL
        )
        """.trimIndent(),
    )
    connection.execSQL(
        "CREATE INDEX IF NOT EXISTS index_chat_sessions_pinned_updatedAtEpochMillis ON chat_sessions (pinned, updatedAtEpochMillis)",
    )
    connection.execSQL(
        """
        CREATE TABLE IF NOT EXISTS chat_turns (
            sessionId TEXT NOT NULL,
            id INTEGER NOT NULL,
            user TEXT NOT NULL,
            reply TEXT NOT NULL,
            requestMessages TEXT,
            PRIMARY KEY (sessionId, id),
            FOREIGN KEY (sessionId) REFERENCES chat_sessions (id) ON UPDATE NO ACTION ON DELETE CASCADE
        )
        """.trimIndent(),
    )
    connection.execSQL(
        """
        CREATE TABLE IF NOT EXISTS chat_active_session (
            sessionId TEXT,
            id INTEGER NOT NULL PRIMARY KEY,
            FOREIGN KEY (sessionId) REFERENCES chat_sessions (id) ON UPDATE NO ACTION ON DELETE SET NULL
        )
        """.trimIndent(),
    )
    connection.execSQL(
        "CREATE INDEX IF NOT EXISTS index_chat_active_session_sessionId ON chat_active_session (sessionId)",
    )
}
