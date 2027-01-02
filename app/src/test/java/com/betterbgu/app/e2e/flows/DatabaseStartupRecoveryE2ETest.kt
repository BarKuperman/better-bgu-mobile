package com.betterbgu.app.e2e.flows

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.database.DatabaseLoadErrorKind
import com.betterbgu.app.core.database.DatabaseLoadErrorRules
import com.betterbgu.app.ui.theme.BetterBguTheme
import com.betterbgu.app.ui.theme.DatabaseErrorScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DatabaseStartupRecoveryE2ETest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun verifyReadable_catchesRoomSchemaMismatch_andDeleteDatabaseFilesRecoversCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppDatabase.deleteDatabaseFiles(context)

        // Create a real SQLite DB at version 16 with a mismatched Room identity hash
        val dbFile = context.getDatabasePath(AppDatabase.DATABASE_NAME)
        dbFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { raw ->
            raw.version = 16
            raw.execSQL(
                "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)",
            )
            raw.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, 'stale_incompatible_hash')",
            )
        }

        val brokenDb = AppDatabase.build(context)
        val probeResult = runCatching { AppDatabase.verifyReadable(brokenDb) }
        runCatching { brokenDb.close() }

        assertTrue("Expected schema mismatch DB to fail verifyReadable", probeResult.isFailure)
        val classified = DatabaseLoadErrorRules.classify(probeResult.exceptionOrNull()!!)
        assertEquals(DatabaseLoadErrorKind.SCHEMA_MISMATCH, classified.kind)

        // Deleting database files wipes the incompatible DB + sidecars and allows fresh open
        AppDatabase.deleteDatabaseFiles(context)
        assertFalse(dbFile.exists())

        val freshDb = AppDatabase.build(context)
        try {
            val freshProbe = runCatching { AppDatabase.verifyReadable(freshDb) }
            assertTrue("Expected fresh DB to open cleanly, got ${freshProbe.exceptionOrNull()}", freshProbe.isSuccess)
        } finally {
            freshDb.close()
            AppDatabase.deleteDatabaseFiles(context)
        }
    }

    @Test
    fun verifyReadable_catchesUnsupportedDatabaseDowngrade() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppDatabase.deleteDatabaseFiles(context)

        val dbFile = context.getDatabasePath(AppDatabase.DATABASE_NAME)
        dbFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { raw ->
            raw.version = 99
        }

        val brokenDb = AppDatabase.build(context)
        val probeResult = runCatching { AppDatabase.verifyReadable(brokenDb) }
        runCatching { brokenDb.close() }
        AppDatabase.deleteDatabaseFiles(context)

        assertTrue("Expected unsupported downgrade to fail verifyReadable", probeResult.isFailure)
        val classified = DatabaseLoadErrorRules.classify(probeResult.exceptionOrNull()!!)
        assertEquals(DatabaseLoadErrorKind.SCHEMA_MISMATCH, classified.kind)
    }

    @Test
    fun databaseErrorScreen_exposesRetryDetailsAndConfirmedReset() {
        val error = DatabaseLoadErrorRules.classify(
            IllegalStateException("Room cannot verify the data integrity."),
        )
        var retryClicks = 0
        var resetClicks = 0

        composeRule.setContent {
            BetterBguTheme {
                DatabaseErrorScreen(
                    error = error,
                    isResetting = false,
                    resetErrorMessage = null,
                    onRetry = { retryClicks++ },
                    onResetDatabase = { resetClicks++ },
                )
            }
        }

        composeRule.onNodeWithText("Local database needs a reset").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performScrollTo().performClick()
        assertEquals(1, retryClicks)

        // Expand technical details
        composeRule.onNodeWithText("Technical details").performScrollTo().performClick()
        composeRule.onNodeWithText("Copy diagnostics").performScrollTo().assertIsDisplayed()

        // Tap Reset -> requires explicit dialog confirmation before invoking callback
        composeRule.onNodeWithText("Reset local database").performScrollTo().performClick()
        assertEquals(0, resetClicks)
        composeRule.onNodeWithText("Reset local database?").assertIsDisplayed()
        composeRule.onNodeWithText("Reset database").performClick()
        assertEquals(1, resetClicks)
    }
}
