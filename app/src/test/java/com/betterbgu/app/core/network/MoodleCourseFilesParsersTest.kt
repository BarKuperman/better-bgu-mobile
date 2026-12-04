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

    @Test
    fun `filters uservisible boolean false, maps Moodle 4_5 delegated subsections, and respects resource sortorder`() {
        val json = """
            [
              {
                "id": 10,
                "section": 1,
                "name": "Week 1 &amp; Intro",
                "visible": 1,
                "uservisible": true,
                "modules": [
                  {
                    "id": 1001,
                    "modname": "url",
                    "name": "Locked Exam Link",
                    "visible": 1,
                    "uservisible": false,
                    "url": "https://moodle.bgu.ac.il/moodle/mod/url/view.php?id=1001"
                  },
                  {
                    "id": 1002,
                    "modname": "resource",
                    "name": "Multi-file Guide",
                    "visible": 1,
                    "uservisible": true,
                    "contents": [
                      {"type": "file", "filename": "style.css", "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/1/style.css", "sortorder": 0},
                      {"type": "file", "filename": "index.html", "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/1/index.html", "sortorder": 1, "mimetype": "text/html"}
                    ]
                  },
                  {
                    "id": 1003,
                    "instance": 77,
                    "modname": "subsection",
                    "name": "Lab Solutions",
                    "visible": 1,
                    "uservisible": true
                  }
                ]
              },
              {
                "id": 11,
                "section": 2,
                "name": "Locked Section",
                "visible": 1,
                "uservisible": false,
                "modules": [
                  {
                    "id": 2001,
                    "modname": "url",
                    "name": "Hidden Link",
                    "visible": 1,
                    "uservisible": true,
                    "url": "https://moodle.bgu.ac.il/moodle/mod/url/view.php?id=2001"
                  }
                ]
              },
              {
                "id": 99,
                "section": 8,
                "name": "<span class=\"course-mod_subsection\">Lab Solutions</span>",
                "visible": 1,
                "uservisible": true,
                "component": "mod_subsection",
                "itemid": 77,
                "modules": [
                  {
                    "id": 3001,
                    "modname": "resource",
                    "name": "Lab 1 PDF",
                    "visible": 1,
                    "uservisible": true,
                    "contents": [
                      {"type": "file", "filename": "lab1.pdf", "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/2/lab1.pdf", "sortorder": 1, "mimetype": "application/pdf"}
                    ]
                  }
                ]
              }
            ]
        """.trimIndent()

        val items = MoodleCourseFilesParsers.parseCourseContentsJson(json, courseId = 500L)
        assertEquals(2, items.size)

        // Multi-file resource picks sortorder=1 (index.html) and unescapes section name
        assertEquals("Week 1 & Intro", items[0].sectionName)
        assertEquals(1, items[0].sectionIndex)
        assertEquals("index.html", items[0].filename)
        assertEquals("text/html", items[0].mimeType)

        // Delegated subsection inherits parent sectionIndex and displays "Parent › Subsection"
        assertEquals(1, items[1].sectionIndex)
        assertEquals("Week 1 & Intro › Lab Solutions", items[1].sectionName)
        assertEquals("lab1.pdf", items[1].filename)
    }

    @Test
    fun `HTML fallback handles delegated subsections without duplicate folders, inline folders, and nested folder subpaths`() {
        val courseHtml = """
            <ul class="topics">
              <li id="section-2" class="section course-section main" data-number="2" data-sectionname="Week 2">
                <h3 class="sectionname">Week 2</h3>
                <ul>
                  <li class="activity modtype_folder" id="module-601" data-id="601">
                    <span class="instancename">Inline Notes<span class="accesshide"> Folder</span></span>
                    <div class="foldertree">
                      <ul>
                        <li><span class="fp-filename"><a href="/moodle/pluginfile.php/50/mod_folder/content/0/PartA/slides.pdf?forcedownload=1">slides.pdf</a></span></li>
                        <li><span class="fp-filename"><a href="/moodle/pluginfile.php/50/mod_folder/content/0/PartB/slides.pdf?forcedownload=1">slides.pdf</a></span></li>
                      </ul>
                    </div>
                  </li>
                  <li class="activity modtype_subsection">
                    <ul class="p-0">
                      <li id="section-9" class="section course-section main delegated-section" data-number="9" data-sectionname="Extra Reading">
                        <h4 class="sectionname">Extra Reading</h4>
                        <ul>
                          <li class="activity modtype_folder">
                            <a href="/moodle/mod/folder/view.php?id=602"><span class="instancename">Papers</span></a>
                          </li>
                        </ul>
                      </li>
                    </ul>
                  </li>
                </ul>
              </li>
            </ul>
        """.trimIndent()

        val parsed = MoodleCourseFilesParsers.parseCourseFilesFromHtml(
            html = courseHtml,
            baseUrl = "https://moodle.bgu.ac.il/moodle/course/view.php?id=500",
            courseId = 500L,
        )

        // Inline folder yields both PartA/slides.pdf and PartB/slides.pdf with distinct subpaths
        assertEquals(2, parsed.directItems.size)
        assertEquals("Week 2", parsed.directItems[0].sectionName)
        assertEquals("/PartA/", parsed.directItems[0].folderSubpath)
        assertEquals("PartA/slides.pdf", parsed.directItems[0].moduleName)
        assertEquals("/PartB/", parsed.directItems[1].folderSubpath)
        assertEquals("PartB/slides.pdf", parsed.directItems[1].moduleName)

        // Folder inside delegated subsection appears ONCE under "Week 2 › Extra Reading"
        assertEquals(1, parsed.folderStubs.size)
        assertEquals(602L, parsed.folderStubs[0].moduleId)
        assertEquals(2, parsed.folderStubs[0].sectionIndex)
        assertEquals("Week 2 › Extra Reading", parsed.folderStubs[0].sectionName)
    }
}
