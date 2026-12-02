package com.betterbgu.app.feature.videos

import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.database.LectureEntity
import com.betterbgu.app.core.database.StreamRole
import com.betterbgu.app.core.database.WatchProgressEntity
import com.betterbgu.app.feature.player.formatDurationMs
import org.junit.Assert.assertEquals
import org.junit.Test

class CourseVideosFilterSortTest {

    private fun sampleRows(): List<LectureRowItem> {
        val l1 = LectureRowItem(
            lecture = LectureEntity(
                id = 1L,
                courseId = 68800L,
                title = "הרצאה 1 - מבוא",
                groupName = "Group 01",
                durationText = "1:00:00",
                durationSeconds = 3600L,
                lecturer = "Prof. Segal",
                createdDateText = "01-11-2025 10:00:00",
                createdAtEpochMs = 1_762_000_000_000L,
                thumbnailUrl = null,
                viewUrl = "",
                isDualStream = false,
                orderIndex = 2,
            ),
            progress = WatchProgressEntity(
                lectureId = 1L,
                courseId = 68800L,
                positionMs = 3_500_000L,
                durationMs = 3_600_000L,
                isWatched = true,
                updatedAt = 1L,
            ),
            downloads = listOf(
                DownloadEntity(
                    downloadKey = StreamRole.key(1L, StreamRole.PRIMARY),
                    lectureId = 1L,
                    courseId = 68800L,
                    streamRole = StreamRole.PRIMARY,
                    title = "הרצאה 1 - מבוא",
                    courseName = "Data Comm",
                    sourceUrl = "",
                    localFilePath = "/tmp/1.mp4",
                    subtitlePathsJson = null,
                    bytesDownloaded = 100L,
                    totalBytes = 100L,
                    status = DownloadStatus.COMPLETED,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            ),
        )

        val l2 = LectureRowItem(
            lecture = LectureEntity(
                id = 2L,
                courseId = 68800L,
                title = "Lecture 2 - TCP Flow Control",
                groupName = "Group 02",
                durationText = "55:00",
                durationSeconds = 3300L,
                lecturer = "Dr. Cohen",
                createdDateText = "08-11-2025 10:00:00",
                createdAtEpochMs = 1_762_600_000_000L,
                thumbnailUrl = null,
                viewUrl = "",
                isDualStream = true,
                orderIndex = 1,
            ),
            progress = WatchProgressEntity(
                lectureId = 2L,
                courseId = 68800L,
                positionMs = 120_000L,
                durationMs = 3_300_000L,
                isWatched = false,
                updatedAt = 2L,
            ),
            downloads = emptyList(),
        )

        val l3 = LectureRowItem(
            lecture = LectureEntity(
                id = 3L,
                courseId = 68800L,
                title = "הרצאה 3 - ניתוב ברשתות",
                groupName = "Group 01",
                durationText = "1:15:00",
                durationSeconds = 4500L,
                lecturer = "Prof. Segal",
                createdDateText = "15-11-2025 10:00:00",
                createdAtEpochMs = 1_763_200_000_000L,
                thumbnailUrl = null,
                viewUrl = "",
                isDualStream = false,
                orderIndex = 0,
            ),
            progress = null,
            downloads = listOf(
                DownloadEntity(
                    downloadKey = StreamRole.key(3L, StreamRole.PRIMARY),
                    lectureId = 3L,
                    courseId = 68800L,
                    streamRole = StreamRole.PRIMARY,
                    title = "הרצאה 3 - ניתוב ברשתות",
                    courseName = "Data Comm",
                    sourceUrl = "",
                    localFilePath = "/tmp/3.mp4",
                    subtitlePathsJson = null,
                    bytesDownloaded = 200L,
                    totalBytes = 200L,
                    status = DownloadStatus.COMPLETED,
                    createdAt = 3L,
                    updatedAt = 3L,
                ),
            ),
        )

        return listOf(l1, l2, l3)
    }

    @Test
    fun `sorts newest first and oldest first accurately`() {
        val rows = sampleRows()
        val newest = LectureListFilter.apply(rows, sortOrder = LectureSortOrder.NEWEST_FIRST)
        assertEquals(listOf(3L, 2L, 1L), newest.map { it.lecture.id })

        val oldest = LectureListFilter.apply(rows, sortOrder = LectureSortOrder.OLDEST_FIRST)
        assertEquals(listOf(1L, 2L, 3L), oldest.map { it.lecture.id })
    }

    @Test
    fun `filters by unwatched, downloaded, group, lecturer, and Hebrew or English search`() {
        val rows = sampleRows()

        assertEquals(listOf(3L, 2L), LectureListFilter.apply(rows, unwatchedOnly = true).map { it.lecture.id })
        assertEquals(listOf(3L, 1L), LectureListFilter.apply(rows, downloadedOnly = true).map { it.lecture.id })
        assertEquals(
            listOf(3L),
            LectureListFilter.apply(rows, unwatchedOnly = true, downloadedOnly = true).map { it.lecture.id },
        )
        assertEquals(listOf(2L), LectureListFilter.apply(rows, selectedGroup = "Group 02").map { it.lecture.id })
        assertEquals(listOf(3L, 1L), LectureListFilter.apply(rows, selectedLecturer = "Prof. Segal").map { it.lecture.id })
        assertEquals(listOf(3L), LectureListFilter.apply(rows, query = "ניתוב").map { it.lecture.id })
        assertEquals(listOf(2L), LectureListFilter.apply(rows, query = "tcp").map { it.lecture.id })
        assertEquals(setOf(2L, 3L), LectureListFilter.unwatchedIds(rows))
    }

    @Test
    fun `formats player duration timestamps cleanly for minutes and hours`() {
        assertEquals("00:00", formatDurationMs(0L))
        assertEquals("05:09", formatDurationMs((5 * 60 + 9) * 1000L))
        assertEquals("1:02:03", formatDurationMs((3600 + 123) * 1000L))
    }
}
