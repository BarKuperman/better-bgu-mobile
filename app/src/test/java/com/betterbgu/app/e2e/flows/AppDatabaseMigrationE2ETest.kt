package com.betterbgu.app.e2e.flows

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.database.ExamRecordEntity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Validates Room's complete non-destructive migration chain (v1 -> v12) under Robolectric:
 * 1. Builds a real SQLite v1 database from the exported `1.json` Room schema file.
 * 2. Seeds representative user rows (course + watch progress).
 * 3. Upgrades through all 11 real migrations (`MIGRATION_1_2` .. `MIGRATION_11_12`) via
 *    `Room.databaseBuilder`, triggering Room's KSP-generated v12 schema validation across every
 *    table, column, type, nullability, default value, primary key, and index.
 * 4. Verifies v1 user data survived intact and v12 DAOs operate cleanly.
 */
@RunWith(AndroidJUnit4::class)
class AppDatabaseMigrationE2ETest {

    @Test
    fun migrate1To12_preservesUserData_andPassesRoomV12SchemaValidation() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbName = "migration-e2e-v1-to-v12.db"
        context.deleteDatabase(dbName)

        // 1. Load exported v1 schema JSON and create a real SQLite v1 database
        val schemaFile = resolveSchemaFile(version = 1)
        val v1Statements = extractCreateStatementsFromRoomSchema(schemaFile)
        assertTrue("Expected CREATE TABLE statements in 1.json", v1Statements.isNotEmpty())

        val v1Config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        for (sql in v1Statements) {
                            db.execSQL(sql)
                        }
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            )
            .build()

        FrameworkSQLiteOpenHelperFactory().create(v1Config).use { helper ->
            val db = helper.writableDatabase
            db.execSQL(
                """
                INSERT INTO courses (
                    id, fullname, shortname, courseCategory, viewUrl, courseImage,
                    isFavourite, isInProgress, isPinned, teachers, startDate, endDate, visible, lastSyncedAt
                ) VALUES (
                    68800, '202.1.2081 - מערכות הפעלה', 'OS-2026', 'CS',
                    'https://moodle.bgu.ac.il/moodle/course/view.php?id=68800', NULL,
                    1, 1, 0, 'Prof. Cohen', 1730000000, 0, 1, 1763200000000
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO watch_progress (
                    lectureId, courseId, positionMs, durationMs, isWatched, updatedAt
                ) VALUES (
                    55001, 68800, 125000, 3600000, 0, 1763200000000
                )
                """.trimIndent(),
            )
        }

        // 2. Open with real Room AppDatabase (v12) and run all 11 migrations + Room schema validation
        val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11,
                AppDatabase.MIGRATION_11_12,
            )
            .allowMainThreadQueries()
            .build()

        try {
            // Triggers SQLite migration + Room's full column/type/index validation against v12
            val preservedCourse = runBlocking { roomDb.courseDao().getCourseById(68800L) }
            assertNotNull("Course seeded in v1 must survive migration to v12", preservedCourse)
            assertEquals("202.1.2081 - מערכות הפעלה", preservedCourse?.fullname)
            assertTrue(preservedCourse?.isFavourite == true)

            val preservedProgress = runBlocking { roomDb.watchProgressDao().getProgress(55001L) }
            assertNotNull("Watch progress seeded in v1 must survive migration to v12", preservedProgress)
            assertEquals(125_000L, preservedProgress?.positionMs)

            // Verify newer v11/v12 tables work after migration
            runBlocking {
                roomDb.examDao().upsertAll(
                    listOf(
                        ExamRecordEntity(
                            id = "exam_1",
                            semesterOrder = 0,
                            semesterTitle = "שנה\"ל תשפ''ז סמסטר א'",
                            courseNumber = "20212081",
                            courseName = "מערכות הפעלה",
                            groupNumber = "1",
                            examPeriod = "תום סמסטר",
                            moed = "א'",
                            examDateText = "05.02.2027",
                            examDateEpochDay = 20854L,
                            notebookStatus = "NOT_HELD",
                            notebookStatusText = "הבחינה טרם התקיימה",
                            scanInputName = null,
                            scanInputValue = null,
                            examGradeText = null,
                            examGradeValue = null,
                            finalGradeText = null,
                            finalGradeValue = null,
                            gradeStatus = "PENDING",
                            gradeStatusText = "אין",
                            publishedAtText = "",
                            publishedAtEpochMs = 0L,
                            localPdfPath = null,
                            rowOrder = 0,
                            lastSyncedAt = 1763200000000L,
                        ),
                    ),
                )
                assertEquals(1, roomDb.examDao().getAllOnce().size)
            }
        } finally {
            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun resolveSchemaFile(version: Int): File {
        val relative = "schemas/com.betterbgu.app.core.database.AppDatabase/$version.json"
        val candidates = listOf(
            File(relative),
            File("app/$relative"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate Room schema file $relative from cwd=${File(".").absolutePath}")
    }

    private fun extractCreateStatementsFromRoomSchema(schemaFile: File): List<String> {
        val root = Json.parseToJsonElement(schemaFile.readText(Charsets.UTF_8)).jsonObject
        val entities = root["database"]!!.jsonObject["entities"]!!.jsonArray
        val statements = mutableListOf<String>()
        for (entityEl in entities) {
            val entity = entityEl.jsonObject
            val tableName = entity["tableName"]!!.jsonPrimitive.content
            val createSql = entity["createSql"]!!.jsonPrimitive.content
                .replace("\${TABLE_NAME}", tableName)
            statements += createSql
            entity["indices"]?.jsonArray?.forEach { idxEl ->
                val idxSql = idxEl.jsonObject["createSql"]!!.jsonPrimitive.content
                    .replace("\${TABLE_NAME}", tableName)
                statements += idxSql
            }
        }
        return statements
    }
}
