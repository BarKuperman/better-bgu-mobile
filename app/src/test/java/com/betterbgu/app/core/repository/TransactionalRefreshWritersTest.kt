package com.betterbgu.app.core.repository

import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.database.CourseGradeItemEntity
import com.betterbgu.app.core.database.CourseGradeSummaryEntity
import com.betterbgu.app.core.database.CoursePageModuleEntity
import com.betterbgu.app.core.database.CoursePageSectionEntity
import com.betterbgu.app.core.network.CourseFileDownloadStatus
import com.betterbgu.app.core.network.CourseFileItemType
import com.betterbgu.app.core.network.MoodleCookieJar
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.network.MoodleMobileClient
import com.betterbgu.app.core.network.ParsedCourseFile
import com.betterbgu.app.core.network.ParsedCoursePage
import com.betterbgu.app.core.network.ParsedCoursePageModule
import com.betterbgu.app.core.network.ParsedCoursePageSection
import com.betterbgu.app.core.network.ParsedGradeItem
import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.core.security.StoredCredentials
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class TransactionalRefreshWritersTest {

    private class InMemoryCoursePageStore(
        initialSections: List<CoursePageSectionEntity>,
        initialModules: List<CoursePageModuleEntity>,
        initialFiles: List<CourseFileEntity>,
        initialSyncs: Map<Pair<Long, String>, Long>,
    ) : CoursePageRefreshStore {
        var sections: MutableList<CoursePageSectionEntity> = initialSections.toMutableList()
        var modules: MutableList<CoursePageModuleEntity> = initialModules.toMutableList()
        var files: MutableList<CourseFileEntity> = initialFiles.toMutableList()
        var syncs: MutableMap<Pair<Long, String>, Long> = initialSyncs.toMutableMap()

        var inTransaction: Boolean = false
        var transactionCount: Int = 0
        var failOnUpsertSections: Boolean = false
        var failOnUpsertModules: Boolean = false
        val observedCommittedSnapshots = mutableListOf<Pair<Int, Int>>()

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            transactionCount++
            val savedSections = sections.toList()
            val savedModules = modules.toList()
            val savedFiles = files.toList()
            val savedSyncs = syncs.toMap()
            inTransaction = true
            return try {
                val res = block()
                observedCommittedSnapshots += sections.size to modules.size
                res
            } catch (t: Throwable) {
                // Roll back full snapshot on any failure inside the transaction
                sections = savedSections.toMutableList()
                modules = savedModules.toMutableList()
                files = savedFiles.toMutableList()
                syncs = savedSyncs.toMutableMap()
                throw t
            } finally {
                inTransaction = false
            }
        }

        override suspend fun getPageModulesByCourseOnce(courseId: Long): List<CoursePageModuleEntity> =
            modules.filter { it.courseId == courseId }

        override suspend fun deleteSectionsForCourse(courseId: Long) {
            assertTrue("deleteSectionsForCourse must run inside a transaction", inTransaction)
            sections.removeAll { it.courseId == courseId }
        }

        override suspend fun deleteModulesForCourse(courseId: Long) {
            assertTrue("deleteModulesForCourse must run inside a transaction", inTransaction)
            modules.removeAll { it.courseId == courseId }
        }

        override suspend fun upsertSections(sections: List<CoursePageSectionEntity>) {
            assertTrue("upsertSections must run inside a transaction", inTransaction)
            if (failOnUpsertSections) throw IOException("Injected failure between delete and upsertSections")
            val byKey = this.sections.associateBy { it.sectionKey }.toMutableMap()
            sections.forEach { byKey[it.sectionKey] = it }
            this.sections = byKey.values.toMutableList()
        }

        override suspend fun upsertModules(modules: List<CoursePageModuleEntity>) {
            assertTrue("upsertModules must run inside a transaction", inTransaction)
            if (failOnUpsertModules) throw IOException("Injected failure between delete and upsertModules")
            val byId = this.modules.associateBy { it.id }.toMutableMap()
            modules.forEach { byId[it.id] = it }
            this.modules = byId.values.toMutableList()
        }

        override suspend fun getFilesByCourseOnce(courseId: Long): List<CourseFileEntity> =
            files.filter { it.courseId == courseId }

        override suspend fun upsertFiles(files: List<CourseFileEntity>) {
            assertTrue("upsertFiles must run inside a transaction", inTransaction)
            val byId = this.files.associateBy { it.id }.toMutableMap()
            files.forEach { byId[it.id] = it }
            this.files = byId.values.toMutableList()
        }

        override suspend fun deleteFilesByIds(courseId: Long, ids: List<String>) {
            assertTrue("deleteFilesByIds must run inside a transaction", inTransaction)
            this.files.removeAll { it.courseId == courseId && it.id in ids }
        }

        override suspend fun recordSectionSynced(courseId: Long, sectionKey: String, syncedAtMs: Long) {
            assertTrue("recordSectionSynced must run inside a transaction", inTransaction)
            syncs[courseId to sectionKey] = syncedAtMs
        }
    }

    private class InMemoryCourseGradesStore(
        initialItems: List<CourseGradeItemEntity>,
        initialSummaries: Map<Long, CourseGradeSummaryEntity>,
        initialSyncs: Map<Pair<Long, String>, Long>,
    ) : CourseGradesRefreshStore {
        var items: MutableList<CourseGradeItemEntity> = initialItems.toMutableList()
        var summaries: MutableMap<Long, CourseGradeSummaryEntity> = initialSummaries.toMutableMap()
        var syncs: MutableMap<Pair<Long, String>, Long> = initialSyncs.toMutableMap()

        var inTransaction: Boolean = false
        var transactionCount: Int = 0
        var failOnUpsertItems: Boolean = false
        val observedCommittedItemCounts = mutableListOf<Int>()

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            transactionCount++
            val savedItems = items.toList()
            val savedSummaries = summaries.toMap()
            val savedSyncs = syncs.toMap()
            inTransaction = true
            return try {
                val res = block()
                observedCommittedItemCounts += items.size
                res
            } catch (t: Throwable) {
                items = savedItems.toMutableList()
                summaries = savedSummaries.toMutableMap()
                syncs = savedSyncs.toMutableMap()
                throw t
            } finally {
                inTransaction = false
            }
        }

        override suspend fun getGradeItemsByCourseOnce(courseId: Long): List<CourseGradeItemEntity> =
            items.filter { it.courseId == courseId }

        override suspend fun getSectionLastSyncedAt(courseId: Long, sectionKey: String): Long =
            syncs[courseId to sectionKey] ?: 0L

        override suspend fun deleteItemsForCourse(courseId: Long) {
            assertTrue("deleteItemsForCourse must run inside a transaction", inTransaction)
            items.removeAll { it.courseId == courseId }
        }

        override suspend fun upsertItems(items: List<CourseGradeItemEntity>) {
            assertTrue("upsertItems must run inside a transaction", inTransaction)
            if (failOnUpsertItems) throw IOException("Injected failure between deleteItems and upsertItems")
            val byId = this.items.associateBy { it.id }.toMutableMap()
            items.forEach { byId[it.id] = it }
            this.items = byId.values.toMutableList()
        }

        override suspend fun upsertSummary(summary: CourseGradeSummaryEntity) {
            assertTrue("upsertSummary must run inside a transaction", inTransaction)
            summaries[summary.courseId] = summary
        }

        override suspend fun deleteSummaryForCourse(courseId: Long) {
            assertTrue("deleteSummaryForCourse must run inside a transaction", inTransaction)
            summaries.remove(courseId)
        }

        override suspend fun recordSectionSynced(courseId: Long, sectionKey: String, syncedAtMs: Long) {
            assertTrue("recordSectionSynced must run inside a transaction", inTransaction)
            syncs[courseId to sectionKey] = syncedAtMs
        }
    }

    @Test
    fun `course page refresh rolls back sections, modules, files, and sync markers when failure occurs between delete and insert`() =
        runTest {
            val cid = 68513L
            val originalSection = CoursePageSectionEntity(
                sectionKey = "$cid:0",
                courseId = cid,
                sectionId = 10L,
                sectionNumber = 0,
                parentSectionKey = null,
                sortOrder = 0,
                name = "General",
                summaryHtml = "",
                lastSyncedAt = 1_000L,
            )
            val originalModule = CoursePageModuleEntity(
                id = "$cid:100",
                courseId = cid,
                sectionKey = "$cid:0",
                cmId = 100L,
                instanceId = 1L,
                modName = "page",
                name = "Syllabus",
                descriptionHtml = "",
                moduleViewUrl = "https://moodle.bgu.ac.il/moodle/mod/page/view.php?id=100",
                destinationUrl = null,
                pageContentFileUrl = null,
                pageContentHtml = "<p>Cached syllabus</p>",
                remoteModifiedAtMs = 500L,
                sortOrder = 0,
                lastSyncedAt = 1_000L,
            )
            val originalFile = CourseFileEntity(
                id = "$cid:file1",
                courseId = cid,
                courseName = "Systems",
                sectionIndex = 0,
                sectionName = "General",
                moduleId = 200L,
                moduleName = "Slides 1",
                itemType = CourseFileItemType.FILE,
                folderName = null,
                folderSubpath = null,
                filename = "slides1.pdf",
                mimeType = "application/pdf",
                fileSizeBytes = 1024L,
                remoteUrl = "https://moodle.bgu.ac.il/moodle/pluginfile.php/1/slides1.pdf",
                moduleViewUrl = "https://moodle.bgu.ac.il/moodle/mod/resource/view.php?id=200",
                remoteModifiedAtMs = 500L,
                localPath = null,
                downloadedModifiedAtMs = 0L,
                downloadStatus = CourseFileDownloadStatus.NOT_DOWNLOADED,
                lastSyncedAt = 1_000L,
            )

            val store = InMemoryCoursePageStore(
                initialSections = listOf(originalSection),
                initialModules = listOf(originalModule),
                initialFiles = listOf(originalFile),
                initialSyncs = mapOf((cid to "course_page") to 1_000L, (cid to "files") to 1_000L),
            )
            store.failOnUpsertModules = true

            val newPage = ParsedCoursePage(
                sections = listOf(
                    ParsedCoursePageSection(
                        sectionKey = "$cid:0",
                        courseId = cid,
                        sectionId = 10L,
                        sectionNumber = 0,
                        parentSectionKey = null,
                        sortOrder = 0,
                        name = "General Updated",
                        summaryHtml = "",
                    ),
                ),
                modules = listOf(
                    ParsedCoursePageModule(
                        id = "$cid:101",
                        courseId = cid,
                        sectionKey = "$cid:0",
                        cmId = 101L,
                        instanceId = 2L,
                        modName = "resource",
                        name = "New Module",
                        descriptionHtml = "",
                        moduleViewUrl = "https://moodle.bgu.ac.il/moodle/mod/resource/view.php?id=101",
                        destinationUrl = null,
                        pageContentFileUrl = null,
                        remoteModifiedAtMs = 2_000L,
                        sortOrder = 0,
                    ),
                ),
            )

            val result = runCatching {
                CoursePageRefreshWriter.replaceAtomically(
                    store = store,
                    courseId = cid,
                    courseName = "Systems",
                    coursePage = newPage,
                    files = emptyList(),
                    usedHtmlFallback = false,
                    nowMs = 2_000L,
                    localFileExists = { false },
                )
            }

            assertTrue(result.isFailure)
            assertEquals(1, store.transactionCount)
            assertTrue("No partial commit should be emitted on rollback", store.observedCommittedSnapshots.isEmpty())
            assertEquals(listOf(originalSection), store.sections)
            assertEquals(listOf(originalModule), store.modules)
            assertEquals(listOf(originalFile), store.files)
            assertEquals(1_000L, store.syncs[cid to "course_page"])
            assertEquals(1_000L, store.syncs[cid to "files"])

            // Retry succeeds atomically in 1 commit with zero intermediate empty state.
            store.failOnUpsertModules = false
            val summary = CoursePageRefreshWriter.replaceAtomically(
                store = store,
                courseId = cid,
                courseName = "Systems",
                coursePage = newPage,
                files = listOf(
                    ParsedCourseFile(
                        id = "$cid:file2",
                        courseId = cid,
                        sectionIndex = 0,
                        sectionName = "General Updated",
                        moduleId = 201L,
                        moduleName = "Slides 2",
                        itemType = CourseFileItemType.FILE,
                        folderName = null,
                        folderSubpath = null,
                        filename = "slides2.pdf",
                        mimeType = "application/pdf",
                        fileSizeBytes = 2048L,
                        remoteUrl = "https://moodle.bgu.ac.il/moodle/pluginfile.php/2/slides2.pdf",
                        moduleViewUrl = "https://moodle.bgu.ac.il/moodle/mod/resource/view.php?id=201",
                        remoteModifiedAtMs = 2_000L,
                    ),
                ),
                usedHtmlFallback = false,
                nowMs = 2_500L,
                localFileExists = { false },
            )
            assertEquals(1, summary.sectionCount)
            assertEquals(1, summary.moduleCount)
            assertEquals(listOf(1 to 1), store.observedCommittedSnapshots)
            assertEquals(2_500L, store.syncs[cid to "course_page"])
            assertEquals(2_500L, store.syncs[cid to "files"])
        }

    @Test
    fun `course grades refresh rolls back on mid-transaction failure and deletes stale summary when course total is removed`() =
        runTest {
            val cid = 68800L
            val oldHw = CourseGradeItemEntity(
                id = "$cid:1",
                gradeItemId = 1L,
                courseId = cid,
                courseName = "Algorithms",
                itemName = "HW 1",
                itemType = "mod",
                itemModule = "assign",
                cmId = 10L,
                categoryId = 0L,
                categoryName = "",
                sortOrder = 0,
                gradeRaw = 95.0,
                gradeFormatted = "95.00",
                gradeMin = 0.0,
                gradeMax = 100.0,
                rangeFormatted = "0-100",
                percentageFormatted = "95%",
                letterGradeFormatted = "",
                weightFormatted = "",
                averageFormatted = "",
                feedbackHtml = "",
                isHidden = false,
                isLocked = false,
                lastSyncedAt = 1_000L,
            )
            val oldSummary = CourseGradeSummaryEntity(
                courseId = cid,
                courseName = "Algorithms",
                gradeFormatted = "95.00",
                rawGrade = "95.0",
                rank = null,
                lastSyncedAt = 1_000L,
            )

            val store = InMemoryCourseGradesStore(
                initialItems = listOf(oldHw),
                initialSummaries = mapOf(cid to oldSummary),
                initialSyncs = mapOf((cid to "grades") to 1_000L),
            )
            store.failOnUpsertItems = true

            val newItemsWithoutCourseTotal = listOf(
                ParsedGradeItem(
                    id = "$cid:1",
                    gradeItemId = 1L,
                    courseId = cid,
                    courseName = "Algorithms",
                    itemName = "HW 1",
                    itemType = "mod",
                    itemModule = "assign",
                    cmId = 10L,
                    categoryId = 0L,
                    categoryName = "",
                    sortOrder = 0,
                    gradeRaw = 98.0,
                    gradeFormatted = "98.00",
                    gradeMin = 0.0,
                    gradeMax = 100.0,
                    rangeFormatted = "0-100",
                    percentageFormatted = "98%",
                    letterGradeFormatted = "",
                    weightFormatted = "",
                    averageFormatted = "",
                    feedbackHtml = "",
                    isHidden = false,
                    isLocked = false,
                ),
            )

            // 1. Injected failure between deleteItemsForCourse and upsertItems rolls everything back.
            val failed = runCatching {
                CourseGradesRefreshWriter.replaceAtomically(
                    store = store,
                    courseId = cid,
                    courseName = "Algorithms",
                    fetchedItems = newItemsWithoutCourseTotal,
                    usedHtmlFallback = false,
                    nowMs = 2_000L,
                )
            }
            assertTrue(failed.isFailure)
            assertEquals(listOf(oldHw), store.items)
            assertEquals(oldSummary, store.summaries[cid])
            assertEquals(1_000L, store.syncs[cid to "grades"])
            assertTrue(store.observedCommittedItemCounts.isEmpty())

            // 2. Successful refresh with no course total row removes the stale CourseGradeSummaryEntity.
            store.failOnUpsertItems = false
            val summary = CourseGradesRefreshWriter.replaceAtomically(
                store = store,
                courseId = cid,
                courseName = "Algorithms",
                fetchedItems = newItemsWithoutCourseTotal,
                usedHtmlFallback = false,
                nowMs = 3_000L,
            )
            assertEquals(1, summary.itemCount)
            assertEquals("", summary.courseTotalFormatted)
            assertEquals(listOf(1), store.observedCommittedItemCounts)
            assertEquals(98.0, store.items.single().gradeRaw)
            assertNull("Removed course total must not survive as a stale summary", store.summaries[cid])
            assertEquals(3_000L, store.syncs[cid to "grades"])
        }

    @Test
    fun `invalid snapshot fails validation before opening transaction or deleting cached rows`() = runTest {
        val cid = 68800L
        val store = InMemoryCourseGradesStore(
            initialItems = emptyList(),
            initialSummaries = emptyMap(),
            initialSyncs = emptyMap(),
        )
        val duplicateItems = listOf(
            ParsedGradeItem(
                id = "$cid:1",
                gradeItemId = 1L,
                courseId = cid,
                courseName = "Algo",
                itemName = "HW 1",
                itemType = "mod",
                itemModule = "assign",
                cmId = 1L,
                categoryId = 0L,
                categoryName = "",
                sortOrder = 0,
                gradeRaw = 90.0,
                gradeFormatted = "90",
                gradeMin = 0.0,
                gradeMax = 100.0,
                rangeFormatted = "",
                percentageFormatted = "",
                letterGradeFormatted = "",
                weightFormatted = "",
                averageFormatted = "",
                feedbackHtml = "",
                isHidden = false,
                isLocked = false,
            ),
            ParsedGradeItem(
                id = "$cid:1",
                gradeItemId = 1L,
                courseId = cid,
                courseName = "Algo",
                itemName = "HW 1 dup",
                itemType = "mod",
                itemModule = "assign",
                cmId = 1L,
                categoryId = 0L,
                categoryName = "",
                sortOrder = 1,
                gradeRaw = 90.0,
                gradeFormatted = "90",
                gradeMin = 0.0,
                gradeMax = 100.0,
                rangeFormatted = "",
                percentageFormatted = "",
                letterGradeFormatted = "",
                weightFormatted = "",
                averageFormatted = "",
                feedbackHtml = "",
                isHidden = false,
                isLocked = false,
            ),
        )

        val res = runCatching {
            CourseGradesRefreshWriter.replaceAtomically(
                store = store,
                courseId = cid,
                courseName = "Algo",
                fetchedItems = duplicateItems,
                usedHtmlFallback = false,
                nowMs = 1_000L,
            )
        }
        assertTrue(res.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, store.transactionCount)
    }

    @Test
    fun `mobile client rejects malformed course contents and grade items responses before DB writes`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val jar = MoodleCookieJar()
            val http = MoodleHttpClient.create(jar)
            val creds = object : CredentialProvider {
                override val hasCredentialsFlow: Flow<Boolean> = MutableStateFlow(true)
                override suspend fun saveCredentials(username: String, password: String) {}
                override suspend fun getCredentials(): StoredCredentials = StoredCredentials("u", "p")
                override suspend fun getUsername(): String = "u"
                override suspend fun hasCredentials(): Boolean = true
                override suspend fun getMobileToken(): String = "tok"
                override suspend fun getMoodleUserId(): Long = 42L
                override suspend fun clear() {}
            }
            val mobile = MoodleMobileClient(
                httpClient = http,
                credentialProvider = creds,
                baseUrl = server.url("/moodle").toString(),
                minRequestSpacingMs = 0L,
            )

            // Non-JSON HTML 200 for core_course_get_contents
            server.enqueue(MockResponse().setBody("<html>Maintenance</html>"))
            assertTrue(runCatching { mobile.getCourseContentsBundle(1L) }.exceptionOrNull() is IOException)

            // Missing usergrades envelope for gradereport_user_get_grade_items
            server.enqueue(MockResponse().setBody("{}"))
            assertTrue(runCatching { mobile.getCourseGradeItems(1L, "Test") }.exceptionOrNull() is IOException)
        } finally {
            server.shutdown()
        }
    }
}
