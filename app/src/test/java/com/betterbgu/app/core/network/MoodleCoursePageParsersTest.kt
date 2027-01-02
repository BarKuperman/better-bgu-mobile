package com.betterbgu.app.core.network

import com.betterbgu.app.core.database.CoursePageModuleEntity
import com.betterbgu.app.feature.coursehub.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodleCoursePageParsersTest {

    @Test
    fun `parses core_course_get_contents with summaries, labels, pages, subsections, and stealth filtering`() {
        val rawJson = """
            [
              {
                "id": 100,
                "section": 0,
                "name": "General",
                "visible": 1,
                "uservisible": true,
                "summary": "<p>Office hours: <strong>Tue 14:00</strong></p>",
                "component": null,
                "itemid": null,
                "modules": [
                  {
                    "id": 1001,
                    "instance": 11,
                    "modname": "label",
                    "name": "Welcome Note",
                    "description": "<p>Join WhatsApp group at https://example.com/wa</p>",
                    "visible": 1,
                    "uservisible": true,
                    "visibleoncoursepage": 1
                  },
                  {
                    "id": 1002,
                    "instance": 22,
                    "modname": "page",
                    "name": "Course Syllabus",
                    "description": "<p>Grading & rules</p>",
                    "url": "https://moodle.bgu.ac.il/moodle/mod/page/view.php?id=1002",
                    "visible": 1,
                    "uservisible": true,
                    "visibleoncoursepage": 1,
                    "contents": [
                      {
                        "type": "file",
                        "filename": "index.html",
                        "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/5/mod_page/content/1/index.html",
                        "timemodified": 1763200000
                      }
                    ]
                  },
                  {
                    "id": 1003,
                    "instance": 33,
                    "modname": "resource",
                    "name": "Stealth File",
                    "visible": 1,
                    "uservisible": true,
                    "visibleoncoursepage": 0
                  },
                  {
                    "id": 1004,
                    "instance": 44,
                    "modname": "assign",
                    "name": "Restricted HW",
                    "visible": 1,
                    "uservisible": false,
                    "visibleoncoursepage": 1
                  },
                  {
                    "id": 1005,
                    "instance": 55,
                    "modname": "subsection",
                    "name": "Week 1 Recordings",
                    "visible": 1,
                    "uservisible": true,
                    "visibleoncoursepage": 1
                  },
                  {
                    "id": 1006,
                    "instance": 66,
                    "modname": "url",
                    "name": "Zoom Link",
                    "url": "https://moodle.bgu.ac.il/moodle/mod/url/view.php?id=1006",
                    "visible": 1,
                    "uservisible": true,
                    "visibleoncoursepage": 1,
                    "contents": [
                      {
                        "type": "url",
                        "fileurl": "https://bgu.zoom.us/j/123456"
                      }
                    ]
                  }
                ]
              },
              {
                "id": 200,
                "section": 1,
                "name": "Empty Week",
                "visible": 1,
                "uservisible": true,
                "summary": "",
                "modules": []
              },
              {
                "id": 300,
                "section": 99,
                "name": "Week 1 Recordings",
                "visible": 1,
                "uservisible": true,
                "summary": "<p>Slides + videos</p>",
                "component": "mod_subsection",
                "itemid": 55,
                "modules": [
                  {
                    "id": 1007,
                    "instance": 77,
                    "modname": "resource",
                    "name": "Intro.pdf",
                    "url": "https://moodle.bgu.ac.il/moodle/mod/resource/view.php?id=1007",
                    "visible": 1,
                    "uservisible": true,
                    "visibleoncoursepage": 1
                  }
                ]
              }
            ]
        """.trimIndent()

        val parsed = MoodleCoursePageParsers.parseCoursePageJson(rawJson, courseId = 68282L)

        // General + delegated subsection (Empty Week dropped)
        assertEquals(2, parsed.sections.size)
        val general = parsed.sections[0]
        assertEquals("68282_100", general.sectionKey)
        assertNull(general.parentSectionKey)
        assertTrue(general.summaryHtml.contains("Tue 14:00"))

        val sub = parsed.sections[1]
        assertEquals("68282_300", sub.sectionKey)
        assertEquals("68282_100", sub.parentSectionKey)
        assertEquals("Week 1 Recordings", sub.name)

        // General modules in exact order: label, page, subsection anchor, url (stealth 1003 & restricted 1004 skipped)
        val generalMods = parsed.modules.filter { it.sectionKey == general.sectionKey }
        assertEquals(listOf("label", "page", "subsection", "url"), generalMods.map { it.modName })
        assertEquals(
            "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/5/mod_page/content/1/index.html",
            generalMods[1].pageContentFileUrl,
        )
        assertEquals("68282_300", generalMods[2].moduleViewUrl)
        assertEquals("https://bgu.zoom.us/j/123456", generalMods[3].destinationUrl)

        // Delegated subsection child
        val subMods = parsed.modules.filter { it.sectionKey == sub.sectionKey }
        assertEquals(1, subMods.size)
        assertEquals("Intro.pdf", subMods[0].name)
    }

    @Test
    fun `parses Boost course_view HTML fallback with summary, label, page, and delegated subsection`() {
        val html = """
            <ul>
              <li id="section-0" class="section course-section main" data-number="0" data-sectionid="10" data-sectionname="General">
                <div class="summary"><div class="no-overflow"><p>Course intro</p></div></div>
                <ul class="section">
                  <li class="activity modtype_label" id="module-501" data-id="501">
                    <div class="contentwithoutlink"><p>Important announcement note</p></div>
                  </li>
                  <li class="activity modtype_page" id="module-502" data-id="502">
                    <a class="aalink" href="/moodle/mod/page/view.php?id=502">
                      <span class="instancename">Syllabus<span class="accesshide"> Page</span></span>
                    </a>
                  </li>
                  <li class="activity modtype_subsection" id="module-503" data-id="503">
                    <div class="delegated-section" data-number="1" data-sectionid="90" data-sectionname="Lab 1">
                      <ul class="section">
                        <li class="activity modtype_assign" id="module-504" data-id="504">
                          <a class="aalink" href="/moodle/mod/assign/view.php?id=504">
                            <span class="instancename">Lab 1 Submission</span>
                          </a>
                        </li>
                      </ul>
                    </div>
                  </li>
                </ul>
              </li>
            </ul>
        """.trimIndent()

        val parsed = MoodleCoursePageParsers.parseCoursePageHtml(
            html = html,
            courseId = 700L,
            baseUrl = "https://moodle.bgu.ac.il/moodle",
        )

        assertEquals(2, parsed.sections.size)
        assertEquals("General", parsed.sections[0].name)
        assertTrue(parsed.sections[0].summaryHtml.contains("Course intro"))
        assertEquals("Lab 1", parsed.sections[1].name)
        assertEquals(parsed.sections[0].sectionKey, parsed.sections[1].parentSectionKey)

        val generalMods = parsed.modules.filter { it.sectionKey == parsed.sections[0].sectionKey }
        assertEquals(listOf("label", "page", "subsection"), generalMods.map { it.modName })
        assertEquals("Syllabus", generalMods[1].name)

        val subMods = parsed.modules.filter { it.sectionKey == parsed.sections[1].sectionKey }
        assertEquals(1, subMods.size)
        assertEquals("Lab 1 Submission", subMods[0].name)
        assertEquals("assign", subMods[0].modName)
    }

    @Test
    fun `parses mod_page_get_pages_by_courses JSON and mod_page HTML fallback`() {
        val rawJson = """
            {
              "pages": [
                {
                  "id": 12,
                  "coursemodule": 1002,
                  "name": "Course Syllabus",
                  "intro": "<p>Quick summary</p>",
                  "content": "<h2>Grading</h2><p>70% Exam, 30% HW</p>",
                  "timemodified": 1763200000
                }
              ]
            }
        """.trimIndent()

        val map = MoodleCoursePageParsers.parsePagesByCoursesJson(rawJson)
        val page = map[1002L]
        assertNotNull(page)
        assertTrue(page!!.contentHtml.contains("Quick summary"))
        assertTrue(page.contentHtml.contains("70% Exam"))

        val fallbackHtml = """
            <div role="main">
              <div class="box generalbox">
                <div class="no-overflow"><p>Full HTML fallback body</p></div>
              </div>
              <div class="modified">Last modified: Monday</div>
            </div>
        """.trimIndent()
        val parsedFallback = MoodleCoursePageParsers.parseModPageHtml(fallbackHtml)
        assertTrue(parsedFallback.contains("Full HTML fallback body"))
        assertFalse(parsedFallback.contains("Last modified"))
    }

    @Test
    fun `CoursePageSyncRules preserves cached pageContentHtml unless remoteModifiedAtMs changes`() {
        val existing = listOf(
            CoursePageModuleEntity(
                id = "1_1002",
                courseId = 1L,
                sectionKey = "1_10",
                cmId = 1002L,
                instanceId = 22L,
                modName = "page",
                name = "Syllabus",
                descriptionHtml = "",
                moduleViewUrl = "https://moodle.bgu.ac.il/moodle/mod/page/view.php?id=1002",
                destinationUrl = null,
                pageContentFileUrl = null,
                pageContentHtml = "<p>Cached offline body</p>",
                remoteModifiedAtMs = 5_000L,
                sortOrder = 0,
                lastSyncedAt = 1_000L,
            ),
        )
        val unchangedRemote = listOf(
            ParsedCoursePageModule(
                id = "1_1002",
                courseId = 1L,
                sectionKey = "1_10",
                cmId = 1002L,
                instanceId = 22L,
                modName = "page",
                name = "Syllabus",
                descriptionHtml = "",
                moduleViewUrl = "https://moodle.bgu.ac.il/moodle/mod/page/view.php?id=1002",
                destinationUrl = null,
                pageContentFileUrl = null,
                remoteModifiedAtMs = 5_000L,
                sortOrder = 0,
            ),
        )
        val mergedSame = CoursePageSyncRules.mergeModules(unchangedRemote, existing, nowMs = 9_000L)
        assertEquals("<p>Cached offline body</p>", mergedSame[0].pageContentHtml)

        val updatedRemote = listOf(unchangedRemote[0].copy(remoteModifiedAtMs = 6_000L))
        val mergedUpdated = CoursePageSyncRules.mergeModules(updatedRemote, existing, nowMs = 9_500L)
        assertNull(mergedUpdated[0].pageContentHtml)
    }

    @Test
    fun `CourseSection places COURSE_PAGE first and resolves route key`() {
        assertEquals(CourseSection.COURSE_PAGE, CourseSection.entries.first())
        assertEquals(10, CourseSection.entries.size)
        assertEquals(CourseSection.COURSE_PAGE, CourseSection.fromRouteKey("course_page"))
        assertEquals(CourseSection.VIDEOS, CourseSection.fromRouteKey("videos"))
        assertEquals(CourseSection.QUIZZES, CourseSection.fromRouteKey("quizzes"))
        assertEquals(CourseSection.ZOOM, CourseSection.fromRouteKey("zoom"))
        assertEquals(CourseSection.SYLLABUS, CourseSection.fromRouteKey("syllabus"))
        assertTrue(CoursePageSyncRules.isNoteOrPageModule("label"))
        assertTrue(CoursePageSyncRules.isNoteOrPageModule("page"))
        assertFalse(CoursePageSyncRules.isNoteOrPageModule("assign"))
        assertTrue(CoursePageSyncRules.isVideoModule("kalvidres", null, null))
        assertTrue(CoursePageSyncRules.isVideoModule("url", null, "https://video.bgu.ac.il/watch/1"))
    }
}
