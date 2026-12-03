package com.betterbgu.app.core.repository

import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.network.CourseFileDownloadStatus
import com.betterbgu.app.core.network.CourseFileItemType
import com.betterbgu.app.core.network.ParsedCourseFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CourseFileSyncRulesTest {

    @Test
    fun `preserves offline copies, flags updated files, and prunes removed remote-only rows`() {
        val existing = listOf(
            CourseFileEntity(
                id = "1:10:/:hw1.pdf",
                courseId = 1L,
                courseName = "Algorithms",
                sectionIndex = 1,
                sectionName = "Week 1",
                moduleId = 10L,
                moduleName = "HW 1",
                itemType = CourseFileItemType.FILE,
                folderName = null,
                folderSubpath = null,
                filename = "hw1.pdf",
                mimeType = "application/pdf",
                fileSizeBytes = 100_000L,
                remoteUrl = "https://moodle/hw1.pdf",
                moduleViewUrl = "https://moodle/mod/resource/view.php?id=10",
                remoteModifiedAtMs = 1_000L,
                localPath = "/data/files/hw1.pdf",
                downloadedModifiedAtMs = 1_000L,
                downloadStatus = CourseFileDownloadStatus.DOWNLOADED,
                lastSyncedAt = 1_500L,
            ),
            CourseFileEntity(
                id = "1:11:/:hw2.pdf",
                courseId = 1L,
                courseName = "Algorithms",
                sectionIndex = 2,
                sectionName = "Week 2",
                moduleId = 11L,
                moduleName = "HW 2",
                itemType = CourseFileItemType.FILE,
                folderName = null,
                folderSubpath = null,
                filename = "hw2.pdf",
                mimeType = "application/pdf",
                fileSizeBytes = 200_000L,
                remoteUrl = "https://moodle/hw2.pdf",
                moduleViewUrl = "https://moodle/mod/resource/view.php?id=11",
                remoteModifiedAtMs = 2_000L,
                localPath = "/data/files/hw2.pdf",
                downloadedModifiedAtMs = 2_000L,
                downloadStatus = CourseFileDownloadStatus.DOWNLOADED,
                lastSyncedAt = 2_500L,
            ),
            CourseFileEntity(
                id = "1:12:/:deleted_remote.pdf",
                courseId = 1L,
                courseName = "Algorithms",
                sectionIndex = 2,
                sectionName = "Week 2",
                moduleId = 12L,
                moduleName = "Old",
                itemType = CourseFileItemType.FILE,
                folderName = null,
                folderSubpath = null,
                filename = "deleted_remote.pdf",
                mimeType = "application/pdf",
                fileSizeBytes = 50_000L,
                remoteUrl = "https://moodle/old.pdf",
                moduleViewUrl = "https://moodle/mod/resource/view.php?id=12",
                remoteModifiedAtMs = 1_000L,
                localPath = null,
                downloadedModifiedAtMs = 0L,
                downloadStatus = CourseFileDownloadStatus.NOT_DOWNLOADED,
                lastSyncedAt = 2_500L,
            ),
        )

        val remote = listOf(
            ParsedCourseFile(
                id = "1:10:/:hw1.pdf",
                courseId = 1L,
                sectionIndex = 1,
                sectionName = "Week 1",
                moduleId = 10L,
                moduleName = "HW 1",
                itemType = CourseFileItemType.FILE,
                folderName = null,
                folderSubpath = null,
                filename = "hw1.pdf",
                mimeType = "application/pdf",
                fileSizeBytes = 100_000L,
                remoteUrl = "https://moodle/hw1.pdf",
                moduleViewUrl = "https://moodle/mod/resource/view.php?id=10",
                remoteModifiedAtMs = 1_000L, // unchanged
            ),
            ParsedCourseFile(
                id = "1:11:/:hw2.pdf",
                courseId = 1L,
                sectionIndex = 2,
                sectionName = "Week 2",
                moduleId = 11L,
                moduleName = "HW 2 (v2)",
                itemType = CourseFileItemType.FILE,
                folderName = null,
                folderSubpath = null,
                filename = "hw2.pdf",
                mimeType = "application/pdf",
                fileSizeBytes = 250_000L,
                remoteUrl = "https://moodle/hw2.pdf",
                moduleViewUrl = "https://moodle/mod/resource/view.php?id=11",
                remoteModifiedAtMs = 9_000L, // newer than downloadedModifiedAtMs=2_000L
            ),
        )

        val result = CourseFileSyncRules.mergeRemoteWithLocal(
            courseName = "Algorithms",
            remoteFiles = remote,
            existingLocal = existing,
            nowMs = 10_000L,
            localFileExists = { path -> path == "/data/files/hw1.pdf" || path == "/data/files/hw2.pdf" },
        )

        assertEquals(2, result.mergedEntities.size)
        assertEquals(1, result.updatedOfflineCount)
        assertEquals(listOf("1:12:/:deleted_remote.pdf"), result.staleRemoteIdsToDelete)

        val hw1 = result.mergedEntities[0]
        assertEquals("/data/files/hw1.pdf", hw1.localPath)
        assertFalse(hw1.hasRemoteUpdate)

        val hw2 = result.mergedEntities[1]
        assertEquals("/data/files/hw2.pdf", hw2.localPath)
        assertTrue(hw2.hasRemoteUpdate)
    }

    @Test
    fun `resets download status when local disk file is missing`() {
        val existing = listOf(
            CourseFileEntity(
                id = "1:10:/:missing.pdf",
                courseId = 1L,
                courseName = "Algorithms",
                sectionIndex = 1,
                sectionName = "Week 1",
                moduleId = 10L,
                moduleName = "Missing",
                itemType = CourseFileItemType.FILE,
                folderName = null,
                folderSubpath = null,
                filename = "missing.pdf",
                mimeType = "application/pdf",
                fileSizeBytes = 100L,
                remoteUrl = "https://moodle/missing.pdf",
                moduleViewUrl = "https://moodle/mod/resource/view.php?id=10",
                remoteModifiedAtMs = 1_000L,
                localPath = "/data/files/missing.pdf",
                downloadedModifiedAtMs = 1_000L,
                downloadStatus = CourseFileDownloadStatus.DOWNLOADED,
                lastSyncedAt = 1_500L,
            ),
        )
        val remote = listOf(
            ParsedCourseFile(
                id = "1:10:/:missing.pdf",
                courseId = 1L,
                sectionIndex = 1,
                sectionName = "Week 1",
                moduleId = 10L,
                moduleName = "Missing",
                itemType = CourseFileItemType.FILE,
                folderName = null,
                folderSubpath = null,
                filename = "missing.pdf",
                mimeType = "application/pdf",
                fileSizeBytes = 100L,
                remoteUrl = "https://moodle/missing.pdf",
                moduleViewUrl = "https://moodle/mod/resource/view.php?id=10",
                remoteModifiedAtMs = 1_000L,
            ),
        )

        val result = CourseFileSyncRules.mergeRemoteWithLocal(
            courseName = "Algorithms",
            remoteFiles = remote,
            existingLocal = existing,
            nowMs = 5_000L,
            localFileExists = { false },
        )

        assertEquals(CourseFileDownloadStatus.NOT_DOWNLOADED, result.mergedEntities[0].downloadStatus)
        assertNull(result.mergedEntities[0].localPath)
        assertEquals(0, result.updatedOfflineCount)
    }
}
