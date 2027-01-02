package com.betterbgu.app.core.database

import com.betterbgu.app.core.network.LogRedactor

enum class DatabaseLoadErrorKind {
    SCHEMA_MISMATCH,
    CORRUPTED,
    STORAGE_ERROR,
    UNKNOWN,
}

data class DatabaseLoadError(
    val kind: DatabaseLoadErrorKind,
    val title: String,
    val message: String,
    val technicalDetails: String,
)

sealed interface DatabaseLoadState {
    data object Loading : DatabaseLoadState
    data object Ready : DatabaseLoadState
    data class Failed(val error: DatabaseLoadError) : DatabaseLoadState
}

/**
 * Pure-JVM classifier translating Room / SQLite startup failures into safe, actionable
 * recovery messages with redacted diagnostics.
 */
object DatabaseLoadErrorRules {

    fun classify(throwable: Throwable): DatabaseLoadError {
        val chain = collectCauseChain(throwable)
        val combinedText = chain.joinToString("\n") { t ->
            "${t.javaClass.simpleName}: ${t.message.orEmpty()}"
        }

        val kind = when {
            isSchemaOrMigrationError(combinedText) -> DatabaseLoadErrorKind.SCHEMA_MISMATCH
            isCorruptionError(chain, combinedText) -> DatabaseLoadErrorKind.CORRUPTED
            isStorageOrAccessError(chain, combinedText) -> DatabaseLoadErrorKind.STORAGE_ERROR
            else -> DatabaseLoadErrorKind.UNKNOWN
        }

        val (title, message) = when (kind) {
            DatabaseLoadErrorKind.SCHEMA_MISMATCH ->
                "Local database needs a reset" to
                    "The on-device database format does not match this app version. Try updating the app, or reset the local database to rebuild it cleanly."

            DatabaseLoadErrorKind.CORRUPTED ->
                "Local database appears damaged" to
                    "Better BGU couldn't read its local database file. You can retry or reset the local database to recover."

            DatabaseLoadErrorKind.STORAGE_ERROR ->
                "Couldn't open local storage" to
                    "Android couldn't open or write to the app database. Free up device storage and tap Retry, or reset the local database if the issue persists."

            DatabaseLoadErrorKind.UNKNOWN ->
                "Couldn't load local database" to
                    "An unexpected database error occurred while starting Better BGU. Tap Retry, or reset the local database to rebuild it."
        }

        val details = buildTechnicalDetails(chain)
        return DatabaseLoadError(
            kind = kind,
            title = title,
            message = message,
            technicalDetails = details,
        )
    }

    private fun isSchemaOrMigrationError(text: String): Boolean {
        return text.contains("Room cannot verify the data integrity", ignoreCase = true) ||
            text.contains("A migration from", ignoreCase = true) ||
            text.contains("Migration didn't properly handle", ignoreCase = true) ||
            text.contains("Can't downgrade database", ignoreCase = true) ||
            (text.contains("Expected:", ignoreCase = false) && text.contains("Found:", ignoreCase = false)) ||
            text.contains("Pre-packaged database has an invalid schema", ignoreCase = true)
    }

    private fun isCorruptionError(chain: List<Throwable>, text: String): Boolean {
        if (chain.any { it.javaClass.simpleName.contains("SQLiteDatabaseCorruptException", ignoreCase = true) }) {
            return true
        }
        return text.contains("database disk image is malformed", ignoreCase = true) ||
            text.contains("file is not a database", ignoreCase = true) ||
            text.contains("file is encrypted", ignoreCase = true) ||
            text.contains("SQLITE_CORRUPT", ignoreCase = true)
    }

    private fun isStorageOrAccessError(chain: List<Throwable>, text: String): Boolean {
        val storageClassNames = listOf(
            "SQLiteFullException",
            "SQLiteCantOpenDatabaseException",
            "SQLiteDiskIOException",
            "SQLiteReadOnlyDatabaseException",
            "SQLiteAccessPermException",
        )
        if (chain.any { t -> storageClassNames.any { name -> t.javaClass.simpleName.contains(name, ignoreCase = true) } }) {
            return true
        }
        return text.contains("database or disk is full", ignoreCase = true) ||
            text.contains("No space left", ignoreCase = true) ||
            text.contains("ENOSPC", ignoreCase = true) ||
            text.contains("readonly database", ignoreCase = true) ||
            text.contains("unable to open database file", ignoreCase = true)
    }

    private fun collectCauseChain(root: Throwable): List<Throwable> {
        val list = ArrayList<Throwable>(4)
        var current: Throwable? = root
        var depth = 0
        while (current != null && depth < 8 && current !in list) {
            list.add(current)
            current = current.cause
            depth++
        }
        return list
    }

    private fun buildTechnicalDetails(chain: List<Throwable>): String {
        val raw = chain.joinToString("\nCaused by: ") { t ->
            val msg = t.message?.trim().orEmpty()
            if (msg.isEmpty()) t.javaClass.simpleName else "${t.javaClass.simpleName}: $msg"
        }
        return LogRedactor.redact(raw, maxLength = 600)
    }
}
