package com.betterbgu.app.e2e.flows

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.Bgu4uGradeDistributionEntity
import com.betterbgu.app.core.database.Bgu4uTranscriptSummaryEntity
import com.betterbgu.app.core.database.CourseSyllabusEntity
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.MobittiExamEntity
import com.betterbgu.app.core.database.MobittiMessageEntity
import com.betterbgu.app.core.database.WhatIfCourseOverrideEntity
import com.betterbgu.app.core.database.WhatIfCustomCourseEntity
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
 * Validates Room's complete non-destructive migration chain (v1 -> v13) under Robolectric:
 * 1. Builds a real SQLite v1 database from the exported `1.json` Room schema file.
 * 2. Seeds representative user rows (course + watch progress).
 * 3. Upgrades through all 12 real migrations (`MIGRATION_1_2` .. `MIGRATION_12_13`) via
 *    `Room.databaseBuilder`, triggering Room's KSP-generated v13 schema validation across every
 *    table, column, type, nullability, default value, primary key, and index.
 * 4. Verifies v1 user data survived intact and v13 DAOs (including BGU4U tables) operate cleanly.
 */
@RunWith(AndroidJUnit4::class)
class AppDatabaseMigrationE2ETest {

    @Test
    fun migrate1To13_preservesUserData_andPassesRoomV13SchemaValidation() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbName = "migration-e2e-v1-to-v13.db"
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

        // 2. Open with real Room AppDatabase (v13) and run all 12 migrations + Room schema validation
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
                AppDatabase.MIGRATION_12_13,
                AppDatabase.MIGRATION_13_14,
                AppDatabase.MIGRATION_14_15,
                AppDatabase.MIGRATION_15_16,
            )
            .allowMainThreadQueries()
            .build()

        try {
            // Triggers SQLite migration + Room's full column/type/index validation against v13
            val preservedCourse = runBlocking { roomDb.courseDao().getCourseById(68800L) }
            assertNotNull("Course seeded in v1 must survive migration to v13", preservedCourse)
            assertEquals("202.1.2081 - מערכות הפעלה", preservedCourse?.fullname)
            assertTrue(preservedCourse?.isFavourite == true)

            val preservedProgress = runBlocking { roomDb.watchProgressDao().getProgress(55001L) }
            assertNotNull("Watch progress seeded in v1 must survive migration to v13", preservedProgress)
            assertEquals(125_000L, preservedProgress?.positionMs)

            // Verify newer v11/v12/v13 tables work after migration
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

                // Verify v13 BGU4U tables
                roomDb.bgu4uDao().upsertSummary(
                    Bgu4uTranscriptSummaryEntity(
                        degreeCode = "1",
                        degreeTitleHe = "מדעי המחשב",
                        degreeTitleEn = "B.Sc in Computer Science",
                        departmentName = "202 Computer Science",
                        officialGpa = 90.5,
                        officialCredits = 60.0,
                        lastSyncedAt = 1763200000000L,
                    ),
                )
                roomDb.bgu4uDao().upsertAllCourses(
                    listOf(
                        Bgu4uCourseRecordEntity(
                            id = "2027_1_202.1.2041",
                            degreeCode = "1",
                            year = 2027,
                            semester = 1,
                            rowOrder = 0,
                            courseCode = "202.1.2041",
                            courseNumber8 = "20212041",
                            groupNumber = "1",
                            titleHe = "אלגוריתמים",
                            titleEn = "Algorithms",
                            lecturerHe = "ד\"ר לוי",
                            lecturerEn = "Dr. Levi",
                            courseType = "Lecture",
                            gradeRaw = "94",
                            numericGrade = 94,
                            gradeStatus = "GRADED",
                            credits = 5.0,
                            hours = 6.0,
                            moedGradesJson = "[]",
                            lastSyncedAt = 1763200000000L,
                        ),
                    ),
                )
                roomDb.bgu4uDao().upsertDistribution(
                    Bgu4uGradeDistributionEntity(
                        cacheKey = "202.1.2041_2027_1_FINAL_ALL",
                        courseCode = "202.1.2041",
                        year = 2027,
                        semester = 1,
                        kind = "FINAL_ALL",
                        source = "REGISTRAR_PDF",
                        displayTitle = "ציון סופי · כלל הנבחנים",
                        sourceSubtitle = "מנהל תלמידים · דוח רשמי (PDF)",
                        bucketsJson = "[]",
                        totalExaminees = 160,
                        mean = 81.4,
                        stdDev = 12.4,
                        examDate = null,
                        dataDate = null,
                        localPdfPath = null,
                        fetchedAt = 1763200000000L,
                    ),
                )
                assertEquals(1, roomDb.bgu4uDao().getAllCoursesOnce().size)
                assertNotNull(roomDb.bgu4uDao().getDistribution("202.1.2041_2027_1_FINAL_ALL"))

                // Verify v14 Mobitti exams & private messages tables
                roomDb.mobittiDao().upsertAllExams(
                    listOf(
                        MobittiExamEntity(
                            id = "mobitti_exam_1",
                            externalId = "1",
                            courseName = "מערכות הפעלה",
                            term = "א'",
                            examType = "1",
                            dateText = "05/02/2027",
                            examDateEpochDay = 20854L,
                            startTime = "09:00",
                            endTime = null,
                            room = "חדר 201",
                            roomRaw = "חדר 201",
                            building = "בנין 34",
                            campus = "מרכז",
                            lastUpdatedText = "01/02/2027 10:15",
                            registeredToExam = true,
                            lastSyncedAt = 1763200000000L,
                        ),
                    ),
                )
                roomDb.mobittiDao().upsertAllMessages(
                    listOf(
                        MobittiMessageEntity(
                            messageId = "msg_1",
                            sender = "מדור בחינות",
                            title = "שיבוץ חדרים",
                            timeText = "2027-01-01 10:00",
                            sentAtEpochMs = 1767254400000L,
                            fieldsJson = "[]",
                            bodyHtml = "<p>פורסמו חדרי הבחינה</p>",
                            bodyPreview = "פורסמו חדרי הבחינה",
                            isMobittiMessage = true,
                            isAcademicMessage = true,
                            isPinned = false,
                            isRead = false,
                            lastSyncedAt = 1763200000000L,
                        ),
                    ),
                )
                assertEquals(1, roomDb.mobittiDao().getAllExamsOnce().size)
                assertEquals(1, roomDb.mobittiDao().getAllMessagesOnce().size)

                // Verify v15 What-If calculator tables
                roomDb.whatIfDao().upsertOverride(
                    WhatIfCourseOverrideEntity(
                        bgu4uRecordId = "2027_1_202.1.2041",
                        overrideGrade = 98,
                        overrideCredits = 5.0,
                        isIncluded = true,
                        useBreakdown = false,
                        componentsJson = "[]",
                        updatedAt = 1767254400000L,
                    ),
                )
                roomDb.whatIfDao().upsertCustomCourse(
                    WhatIfCustomCourseEntity(
                        id = "custom_1",
                        source = "CATALOG",
                        courseCode = "202.1.3031",
                        title = "מערכות הפעלה",
                        year = 2027,
                        semester = 2,
                        credits = 4.0,
                        directGrade = 92,
                        isIncluded = true,
                        useBreakdown = false,
                        componentsJson = "[]",
                        createdAt = 1767254400000L,
                        updatedAt = 1767254400000L,
                    ),
                )
                assertEquals(1, roomDb.whatIfDao().getAllOverridesOnce().size)
                assertEquals(1, roomDb.whatIfDao().getAllCustomCoursesOnce().size)

                // Verify v16 course_syllabi table
                roomDb.courseSyllabusDao().upsert(
                    CourseSyllabusEntity(
                        courseId = 68800L,
                        syllabusId = 1354L,
                        syllabusUrl = "https://moodle.bgu.ac.il/moodle/local/syllabus_creator/syllabus_view.php?id=1354&preview=1&state=2",
                        status = "AVAILABLE",
                        activeLanguageState = 2,
                        availableLanguagesJson = "[]",
                        hebrewPayloadJson = null,
                        englishPayloadJson = "{\"title\":\"Operating Systems\"}",
                        creditsText = "3.5",
                        sectionsCount = 8,
                        lastSyncedAt = 1763200000000L,
                    ),
                )
                val migratedSyllabus = roomDb.courseSyllabusDao().getByCourseOnce(68800L)
                assertNotNull(migratedSyllabus)
                assertEquals(1354L, migratedSyllabus?.syllabusId)
                assertEquals("3.5", migratedSyllabus?.creditsText)
                roomDb.courseSyllabusDao().updateActiveLanguageState(68800L, 1)
                assertEquals(1, roomDb.courseSyllabusDao().getByCourseOnce(68800L)?.activeLanguageState)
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
