package com.betterbgu.app.core.download

import com.betterbgu.app.core.settings.ExportFolderMode
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineFilePathsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun filenamesKeepOriginalPrefixesAndCase() {
        val name = "123456abcdef_תרגיל MATLAB 01.PDF"
        val a = OfflineFilePaths.courseFile(temp.root, "a", name)
        val b = OfflineFilePaths.courseFile(temp.root, "b", name)
        assertEquals(name, a.name)
        assertEquals(name, b.name)
        assertNotEquals(a.parent, b.parent)
        assertEquals("lecture_01.pdf", OfflineFilePaths.courseFile(temp.root, "c", "lecture_01.pdf").name)
    }

    @Test fun attachmentsSeparateRepliesAndPreserveNames() = runBlocking {
        val name = "Week 1.pdf"
        val a = OfflineFilePaths.attachment(temp.root, 42, "https://example.org/post1/file", name)
        val b = OfflineFilePaths.attachment(temp.root, 42, "https://example.org/post2/file", name)
        assertNotEquals(a, b)
        val old = temp.newFile("42_$name").apply { writeText("original") }
        assertEquals(a, OfflineFilePaths.migrate(old, a) { true })
        assertEquals(name, a.name)
        assertEquals("original", a.readText())
        assertFalse(old.exists())
    }

    @Test fun migrationKeepsOriginalUntilPathIsSavedAndRetriesAfterFailure() = runBlocking {
        val target = OfflineFilePaths.courseFile(temp.root, "abc", "Exam 1.pdf")
        val old = temp.newFile("a9993e364706_Exam 1.pdf").apply { writeText("offline") }
        assertEquals("a9993e364706", target.parentFile?.name)
        val first = OfflineFilePaths.migrate(old, target) {
            assertTrue(old.isFile)
            assertEquals("offline", target.readText())
            throw IOException("path update failed")
        }
        assertEquals(old, first)
        assertEquals("offline", old.readText())
        assertEquals(target, OfflineFilePaths.migrate(old, target) { true })
        assertFalse(old.exists())
        assertEquals(target, OfflineFilePaths.migrate(old, target) { error("already migrated") })
        assertEquals("offline", target.readText())
    }

    @Test fun conflictingDestinationKeepsBothCopies() = runBlocking {
        val old = temp.newFile("old").apply { writeText("one") }
        val target = temp.newFile("target").apply { writeText("two") }
        assertEquals(old, OfflineFilePaths.migrate(old, target) { true })
        assertEquals("one", old.readText())
        assertEquals("two", target.readText())
    }

    @Test fun duplicateExportsNeverOverwrite() {
        val dir = temp.newFolder()
        val source = temp.newFile()
        val names = listOf("Lecture.v2.pdf", "Lecture.v2 (1).pdf", "Lecture.v2 (2).pdf")
        val copies = names.mapIndexed { index, name ->
            source.writeText("copy $index")
            val file = ExportNames.copyToDownloads(source, dir, names.first())
            assertEquals(name, file.name)
            file
        }
        assertEquals(listOf("copy 0", "copy 1", "copy 2"), copies.map { it.readText() })
        assertEquals("Notes (1)", ExportNames.available("Notes") { it == "Notes" })
        assertEquals("Lecture.v2 (1).pdf", ExportNames.available(names.first()) { it in names - names[1] })
    }

    @Test fun exportPathsRespectAppFolderAndDirectModesWithoutCourseSubfolders() {
        assertEquals("Download/BetterBGU", ExportPaths.relativePath("Download", ExportFolderMode.APP_FOLDER))
        assertEquals("Download", ExportPaths.relativePath("Download", ExportFolderMode.DIRECT))
        assertEquals("Movies/BetterBGU", ExportPaths.relativePath("Movies/", ExportFolderMode.APP_FOLDER))
        assertEquals("Movies", ExportPaths.relativePath("Movies/", ExportFolderMode.DIRECT))

        assertEquals("Download/BetterBGU/", ExportPaths.queryRelativePath("Download/BetterBGU"))
        assertEquals("Download/", ExportPaths.queryRelativePath("Download"))

        val root = File(temp.root, "Download")
        assertEquals(File(root, "BetterBGU"), ExportPaths.legacyDirectory(root, ExportFolderMode.APP_FOLDER))
        assertEquals(root, ExportPaths.legacyDirectory(root, ExportFolderMode.DIRECT))

        assertEquals(ExportFolderMode.APP_FOLDER, ExportFolderMode.fromStoredName(null))
        assertEquals(ExportFolderMode.APP_FOLDER, ExportFolderMode.fromStoredName("UNKNOWN"))
        assertEquals(ExportFolderMode.APP_FOLDER, ExportFolderMode.fromStoredName("APP_FOLDER"))
        assertEquals(ExportFolderMode.DIRECT, ExportFolderMode.fromStoredName("DIRECT"))
    }
}
