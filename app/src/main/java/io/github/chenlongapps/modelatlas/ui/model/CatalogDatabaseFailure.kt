package io.github.chenlongapps.modelatlas.ui.model

import android.database.sqlite.SQLiteException

internal fun Exception.isCatalogDatabaseFailure(): Boolean =
    generateSequence<Throwable>(this) { it.cause }.any { cause ->
        cause is SQLiteException || (cause is IllegalStateException && isRoomOpenFailure(cause.message))
    }

// Room reports database open and schema validation failures as IllegalStateException.
private fun isRoomOpenFailure(message: String?): Boolean {
    if (message == null) return false
    return message.startsWith("Unable to open database '") ||
        (message.startsWith("A migration from ") && " was required but not found." in message) ||
        message.startsWith("Migration didn't properly handle:") ||
        message.startsWith("Room cannot verify the data integrity.") ||
        message.startsWith("Pre-packaged database has an invalid schema:")
}
