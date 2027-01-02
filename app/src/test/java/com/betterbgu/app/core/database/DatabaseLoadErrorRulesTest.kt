package com.betterbgu.app.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseLoadErrorRulesTest {

    @Test
    fun `classifies Room schema integrity and migration failures as SCHEMA_MISMATCH`() {
        val integrity = IllegalStateException(
            "Room cannot verify the data integrity. Looks like you've changed schema but forgot to update the version number.",
        )
        val classifiedIntegrity = DatabaseLoadErrorRules.classify(integrity)
        assertEquals(DatabaseLoadErrorKind.SCHEMA_MISMATCH, classifiedIntegrity.kind)
        assertTrue(classifiedIntegrity.technicalDetails.contains("Room cannot verify"))

        val missingMigration = IllegalStateException(
            "A migration from 15 to 16 was required but not found.",
        )
        assertEquals(
            DatabaseLoadErrorKind.SCHEMA_MISMATCH,
            DatabaseLoadErrorRules.classify(missingMigration).kind,
        )

        val downgrade = IllegalStateException("Can't downgrade database from version 17 to 16")
        assertEquals(
            DatabaseLoadErrorKind.SCHEMA_MISMATCH,
            DatabaseLoadErrorRules.classify(downgrade).kind,
        )
    }

    @Test
    fun `classifies SQLite corruption messages as CORRUPTED`() {
        val corrupt = RuntimeException("database disk image is malformed (code 11 SQLITE_CORRUPT)")
        assertEquals(
            DatabaseLoadErrorKind.CORRUPTED,
            DatabaseLoadErrorRules.classify(corrupt).kind,
        )
    }

    @Test
    fun `classifies storage and disk full failures as STORAGE_ERROR`() {
        val diskFull = RuntimeException("database or disk is full (code 13)")
        assertEquals(
            DatabaseLoadErrorKind.STORAGE_ERROR,
            DatabaseLoadErrorRules.classify(diskFull).kind,
        )
    }

    @Test
    fun `classifies unrecognized exceptions as UNKNOWN and redacts sensitive tokens`() {
        val err = RuntimeException("Open failed wstoken=abcdef1234567890 password=mysecret")
        val classified = DatabaseLoadErrorRules.classify(err)
        assertEquals(DatabaseLoadErrorKind.UNKNOWN, classified.kind)
        assertFalse(classified.technicalDetails.contains("abcdef1234567890"))
        assertFalse(classified.technicalDetails.contains("mysecret"))
    }
}
