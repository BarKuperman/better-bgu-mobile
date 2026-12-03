package com.betterbgu.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodleCourseFilesParsersTest {

    @Test
    fun `parses core_course_get_contents JSON with resources, nested folders, URLs, and skips hidden sections`() {
        val raw = """
            [
              {
                "id": 1,
                "name": "כללי",
                "visible": 1,
                "section": 0,
                "modules": [
                  {
                    "id": 1001,
                    "name": "סילבוס הקורס",
                    "modname": "resource",
                    "url": "https://moodle.bgu.ac.il/moodle/mod/resource/view.php?id=1001",
                    "visible": 1,
                    "contents": [
                      {
                        "type": "file",
                        "filename": "Syllabus_2026.pdf",
                        "filepath": "/",
                        "filesize": 430080,
                        "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/9/mod_resource/content/1/Syllabus_2026.pdf",
                        "timemodified": 1761000000,
                        "mimetype": "application/pdf"
                      }
                    ]
                  },
                  {
                    "id": 1002,
                    "name": "Overleaf Template",
                    "modname": "url",
                    "url": "https://moodle.bgu.ac.il/moodle/mod/url/view.php?id=1002",
                    "visible": 1,
                    "contents": [
                      {
                        "type": "url",
                        "filename": "Overleaf",
                        "fileurl": "https://www.overleaf.com/read/bgu-algo",
                        "timemodified": 1761000500
                      }
                    ]
                  },
                  {
                    "id": 1003,
                    "name": "Assignment 1 (excluded for now)",
                    "modname": "assign",
                    "visible": 1
                  }
                ]
              },
              {
                "id": 2,
                "name": "שבוע 3 - גרפים",
                "visible": 1,
                "section": 3,
                "modules": [
                  {
                    "id": 2001,
                    "name": "תרגול 3 - קבצים",
                    "modname": "folder",
                    "url": "https://moodle.bgu.ac.il/moodle/mod/folder/view.php?id=2001",
                    "visible": 1,
                    "contents": [
                      {
                        "type": "file",
                        "filename": "BFS_DFS.pptx",
                        "filepath": "/",
                        "filesize": 2048000,
                        "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/12/mod_folder/content/0/BFS_DFS.pptx",
                        "timemodified": 1762000000,
                        "mimetype": "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                      },
                      {
                        "type": "file",
                        "filename": "dijkstra.py",
                        "filepath": "/code/",
                        "filesize": 4096,
                        "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/12/mod_folder/content/0/code/dijkstra.py",
                        "timemodified": 1762000100,
                        "mimetype": "application/octet-stream"
                      }
                    ]
                  }
                ]
              },
              {
                "id": 3,
                "name": "Hidden Staff Section",
                "visible": 0,
                "section": 4,
                "modules": [
                  {
                    "id": 3001,
                    "name": "Secret Exam",
                    "modname": "resource",
                    "visible": 1,
                    "contents": [
                      {
                        "type": "file",
                        "filename": "secret.pdf",
                        "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/1/secret.pdf"
                      }
                    ]
                  }
                ]
              }
            ]
        """.trimIndent()

        val items = MoodleCourseFilesParsers.parseCourseContentsJson(
            rawJson = raw,
            courseId = 68800L,
            baseUrl = "https://moodle.bgu.ac.il/moodle",
        )

        assertEquals(4, items.size)

        val pdf = items[0]
        assertEquals(CourseFileItemType.FILE, pdf.itemType)
        assertEquals("סילבוס הקורס", pdf.moduleName)
        assertEquals("Syllabus_2026.pdf", pdf.filename)
        assertEquals("application/pdf", pdf.mimeType)
        assertEquals(430080L, pdf.fileSizeBytes)
        assertEquals(1761000000_000L, pdf.remoteModifiedAtMs)
        assertNull(pdf.folderName)

        val link = items[1]
        assertEquals(CourseFileItemType.URL, link.itemType)
        assertEquals("https://www.overleaf.com/read/bgu-algo", link.remoteUrl)
        assertEquals("overleaf.com/read/bgu-algo", link.filename)

        val slides = items[2]
        assertEquals(CourseFileItemType.FOLDER_FILE, slides.itemType)
        assertEquals("תרגול 3 - קבצים", slides.folderName)
        assertNull(slides.folderSubpath)
        assertEquals("BFS_DFS.pptx", slides.moduleName)
        assertEquals(CourseFileCategory.SLIDES, MoodleCourseFilesParsers.inferCategory(slides.filename, slides.mimeType, slides.itemType))

        val code = items[3]
        assertEquals(CourseFileItemType.FOLDER_FILE, code.itemType)
        assertEquals("/code/", code.folderSubpath)
        assertEquals("code/dijkstra.py", code.moduleName)
        assertEquals("text/plain", code.mimeType)
        assertEquals(CourseFileCategory.CODE, MoodleCourseFilesParsers.inferCategory(code.filename, code.mimeType, code.itemType))
    }

    @Test
    fun `parses HTML fallback for course page resources, folders, and links`() {
        val courseHtml = """
            <ul class="topics">
              <li id="section-1" class="section main">
                <h3 class="sectionname">שבוע 1</h3>
                <ul>
                  <li class="activity modtype_resource">
                    <a href="/moodle/mod/resource/view.php?id=501">
                      <span class="instancename">Lecture 1.pdf<span class="accesshide"> File</span></span>
                    </a>
                  </li>
                  <li class="activity modtype_folder">
                    <a href="/moodle/mod/folder/view.php?id=502">
                      <span class="instancename">Code Examples<span class="accesshide"> Folder</span></span>
                    </a>
                  </li>
                  <li class="activity modtype_url">
                    <a href="/moodle/mod/url/view.php?id=503">
                      <span class="instancename">GitHub Repo<span class="accesshide"> URL</span></span>
                    </a>
                  </li>
                </ul>
              </li>
            </ul>
        """.trimIndent()

        val parsed = MoodleCourseFilesParsers.parseCourseFilesFromHtml(
            html = courseHtml,
            baseUrl = "https://moodle.bgu.ac.il/moodle/course/view.php?id=68800",
            courseId = 68800L,
        )

        assertEquals(2, parsed.directItems.size)
        assertEquals("Lecture 1.pdf", parsed.directItems[0].moduleName)
        assertTrue(parsed.directItems[0].remoteUrl.contains("redirect=1"))
        assertEquals(CourseFileItemType.URL, parsed.directItems[1].itemType)
        assertEquals(1, parsed.folderStubs.size)
        assertEquals("Code Examples", parsed.folderStubs[0].folderName)

        val folderHtml = """
            <div class="foldertree">
              <a href="/moodle/pluginfile.php/123/mod_folder/content/0/hw1.pdf?forcedownload=1">
                <span class="fp-filename">hw1.pdf</span>
              </a>
            </div>
        """.trimIndent()

        val folderFiles = MoodleCourseFilesParsers.parseFolderFilesFromHtml(
            html = folderHtml,
            baseUrl = "https://moodle.bgu.ac.il/moodle/mod/folder/view.php?id=502",
            stub = parsed.folderStubs[0],
        )
        assertEquals(1, folderFiles.size)
        assertEquals("hw1.pdf", folderFiles[0].filename)
        assertEquals("Code Examples", folderFiles[0].folderName)
        assertEquals("application/pdf", folderFiles[0].mimeType)
    }
}
