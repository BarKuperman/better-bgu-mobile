package com.betterbgu.app.ui.navigation

import com.betterbgu.app.core.network.HtmlBlock
import com.betterbgu.app.core.network.HtmlInlineSpan
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlinx.coroutines.runBlocking

class MoodleContentLinkTest {
    private val base = "https://moodle.bgu.ac.il/moodle"

    @Test fun resolvesAssignmentAnchorFromAnnouncementHtml() {
        val blocks = MoodleAnnouncementParsers.parseHtmlBlocks(
            """<p><a href="/moodle/mod/assign/view.php?id=123">מטלה</a></p>""",
        )
        val link = (blocks.single() as HtmlBlock.Paragraph).spans.single() as HtmlInlineSpan.Link
        assertEquals(MoodleContentLink(MoodlePage.ASSIGNMENT, 123), MoodleContentLink.parse(link.url))
    }

    @Test fun forumResourceSyncsOnceOnFirstTapAndReusesIndex() = runBlocking {
        val url = "$base/mod/resource/view.php?id=3501699"
        val blocks = MoodleAnnouncementParsers.parseHtmlBlocks("""<p><a href="$url">$url</a></p>""")
        val anchor = (blocks.single() as HtmlBlock.Paragraph).spans.single() as HtmlInlineSpan.Link
        val link = requireNotNull(MoodleContentLink.parse(anchor.url))
        assertEquals(MoodleContentLink(MoodlePage.RESOURCE, 3501699), link)
        val synced = mutableListOf<Long>()
        val index = mutableMapOf<Long, String>()
        repeat(2) {
            val result = resolveResourceLink(link.id, 123L, { index[it] }) { course ->
                synced.add(course)
                index[3501699L] = "file.pdf"
            }
            assertEquals("file.pdf", result)
        }
        assertEquals(listOf(123L), synced)
    }

    @Test fun missingResourceRetriesOnlyWithKnownCourse() = runBlocking {
        val synced = mutableListOf<Long>()
        for (course in listOf(null, 0L, 123L)) {
            assertNull(resolveResourceLink<String>(3501699, course, { null }) { synced.add(it) })
        }
        assertEquals(listOf(123L), synced)
    }

    @Test fun recognizesActivityModuleIdsAndOtherPageIds() {
        val paths = mapOf(
            "mod/assign/view.php?id=42" to MoodlePage.ASSIGNMENT,
            "mod/resource/view.php?id=42" to MoodlePage.RESOURCE,
            "mod/quiz/view.php?id=42" to MoodlePage.QUIZ,
            "course/view.php?id=42" to MoodlePage.COURSE,
            "grade/report/user/index.php?id=42" to MoodlePage.GRADES,
            "mod/forum/discuss.php?d=42" to MoodlePage.DISCUSSION,
        )
        for ((path, page) in paths) {
            assertEquals(MoodleContentLink(page, 42), MoodleContentLink.parse("$base/$path"))
            assertEquals(MoodleContentLink(page, 42), MoodleContentLink.parse("https://moodle.bgu.ac.il/$path"))
        }
    }

    @Test fun rejectsForeignOriginsAndUnknownPaths() {
        for (prefix in listOf(
            "http://moodle.bgu.ac.il", "https://moodle.bgu.ac.il.example.org",
            "https://moodle.bgu.ac.il:444", "https://user@moodle.bgu.ac.il", "$base/other",
        )) assertNull(MoodleContentLink.parse("$prefix/mod/assign/view.php?id=42"))
    }

    @Test fun leavesActionsAndAmbiguousTargetsToBrowser() {
        for (query in listOf(
            "a=12", "id=0", "id=-1", "id=text", "id=1&id=2", "id=1&action=editsubmission",
        )) assertNull(MoodleContentLink.parse("$base/mod/assign/view.php?$query"))
        assertNull(MoodleContentLink.parse("$base/mod/forum/discuss.php?d=4#p12"))
        assertNull(MoodleContentLink.parse("$base/mod/quiz/startattempt.php?id=2"))
        assertNull(MoodleContentLink.parse("$base/mod/resource/view.php?id=42&redirect=1"))
        assertNull(MoodleContentLink.parse("$base/mod/folder/view.php?id=42"))
    }
}
