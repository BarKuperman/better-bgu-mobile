package com.betterbgu.app.core.storage

import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.database.StreamRole
import com.betterbgu.app.core.network.CourseFileDownloadStatus
import com.betterbgu.app.core.network.CourseFileItemType
import org.junit.Assert.assertEquals
import org.junit.Test

class StorageBreakdownCalculatorTest {

    private fun course(id: Long, name: String, accent: String? = null) = CourseEntity(
        id = id,
        fullname = name,
        shortname = name,
        courseCategory = "",
        courseImage = null,
        viewUrl = "",
        teachers = "",
        isFavourite = false,
        isInProgress = true,
        isPinned = false,
        lastSyncedAt = 1L,
        accentColorHex = accent,
    )

    private fun download(
        lectureId: Long,
        courseId: Long,
        courseName: String,
        bytes: Long,
        status: String = DownloadStatus.COMPLETED,
    ) = DownloadEntity(
        downloadKey = StreamRole.key(lectureId, StreamRole.PRIMARY),
        lectureId = lectureId,
        courseId = courseId,
        streamRole = StreamRole.PRIMARY,
        title = "Lecture $lectureId",
        courseName = courseName,
        sourceUrl = "",
        localFilePath = "/tmp/$lectureId.mp4",
        subtitlePathsJson = null,
        bytesDownloaded = bytes,
        totalBytes = bytes,
        status = status,
        errorMessage = null,
        workId = null,
        allowMetered = true,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun offlineFile(id: String, courseId: Long, courseName: String, bytes: Long) = CourseFileEntity(
        id = id,
        courseId = courseId,
        courseName = courseName,
        sectionIndex = 0,
        sectionName = "General",
        moduleId = 1L,
        moduleName = "Slides",
        itemType = CourseFileItemType.FILE,
        folderName = null,
        folderSubpath = "",
        filename = "$id.pdf",
        mimeType = "application/pdf",
        fileSizeBytes = bytes,
        remoteUrl = "",
        moduleViewUrl = "",
        remoteModifiedAtMs = 1L,
        localPath = "/tmp/$id.pdf",
        downloadedModifiedAtMs = 1L,
        downloadStatus = CourseFileDownloadStatus.DOWNLOADED,
        lastSyncedAt = 1L,
    )

    @Test
    fun aggregatesPerCourseSortedLargestFirstWithWatchedAndOrphanedDiskFolders() {
        val c1 = course(1L, "Linear Algebra", "#3F51B5")
        val c2 = course(2L, "Operating Systems", "#00897B")
        val c3Empty = course(3L, "Empty Course")

        val d1 = download(10L, 1L, "Linear Algebra", bytes = 100_000_000L)
        val d2 = download(11L, 1L, "Linear Algebra", bytes = 50_000_000L)
        val d3 = download(20L, 2L, "Operating Systems", bytes = 250_000_000L)

        val f1 = offlineFile("f1", 1L, "Linear Algebra", bytes = 12_000_000L)
        val f2 = offlineFile("f2", 2L, "Operating Systems", bytes = 5_000_000L)

        val overview = StorageBreakdownCalculator.compute(
            courses = listOf(c1, c2, c3Empty),
            downloads = listOf(d1, d2, d3),
            downloadedFiles = listOf(f1, f2),
            watchedLectureIds = setOf(10L, 20L),
            videoDirBytesByCourse = mapOf(
                1L to 155_000_000L, // real disk bytes including VTTs
                2L to 260_000_000L,
                99L to 20_000_000L, // orphaned course directory on disk
            ),
            fileDirBytesByCourse = mapOf(
                1L to 12_500_000L,
                2L to 5_000_000L,
            ),
            downloadActualBytesByKey = mapOf(
                d1.downloadKey to 102_000_000L,
                d3.downloadKey to 255_000_000L,
            ),
            attachmentsCacheBytes = 4_000_000L,
            imageCacheBytes = 8_000_000L,
            calendarCacheBytes = 10_000L,
        )

        // c3Empty is omitted; remaining 3 courses sorted largest-first: c2 (265M), c1 (167.5M), orphan 99 (20M)
        assertEquals(listOf(2L, 1L, 99L), overview.courses.map { it.courseId })
        assertEquals("Operating Systems", overview.courses[0].courseName)
        assertEquals("#00897B", overview.courses[0].accentColorHex)
        assertEquals(265_000_000L, overview.courses[0].totalBytes)
        assertEquals(167_500_000L, overview.courses[1].totalBytes)
        assertEquals("Course #99", overview.courses[2].courseName)
        assertEquals(20_000_000L, overview.courses[2].totalBytes)

        assertEquals(435_000_000L, overview.totalVideoBytes)
        assertEquals(3, overview.totalVideoCount)
        assertEquals(17_500_000L, overview.totalFileBytes)
        assertEquals(2, overview.totalFileCount)
        assertEquals(452_500_000L, overview.totalOfflineBytes)

        assertEquals(2, overview.watchedVideoCount)
        assertEquals(357_000_000L, overview.watchedVideoBytes)

        assertEquals(12_010_000L, overview.totalCacheBytes)
        assertEquals(464_510_000L, overview.grandTotalBytes)
    }

    @Test
    fun formatStorageBytesFormatsHumanReadableUnits() {
        assertEquals("0 B", formatStorageBytes(0L))
        assertEquals("512 B", formatStorageBytes(512L))
        assertEquals("10 KB", formatStorageBytes(10L * 1024L))
        assertEquals("12.5 MB", formatStorageBytes((12.5 * 1024 * 1024).toLong()))
        assertEquals("1.50 GB", formatStorageBytes((1.5 * 1024 * 1024 * 1024).toLong()))
    }
}
