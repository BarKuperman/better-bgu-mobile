package com.betterbgu.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class MoodleZoomParsersTest {

    private val bguSampleHtml = """
        <!DOCTYPE html>
        <html dir="ltr" lang="en">
        <body>
        <header id="page-header">
            <div class="page-header-headings"><h1 class="h2">Zoom Links</h1></div>
        </header>
        <div role="main">
            <h2>Zoom Meetings</h2>
            <div class="tab">
              <button class="tablinks" onclick="openTab(event, 'Meetings')">Upcoming Meetings</button>
              <button class="tablinks" onclick="openTab(event, 'Recordings')">Cloud Recordings</button>
            </div>
            <div id="Meetings" class="tabcontent">
            <div class="table-responsive"><table class="generaltable mod_index">
            <thead>
            <tr>
            <th class="header c0" scope="col">Topic</th>
            <th class="header c1" scope="col">Host</th>
            <th class="header c2" scope="col">Start Time</th>
            <th class="header c3" scope="col">Mode (registered)</th>
            <th class="header c4" scope="col">Duration</th>
            <th class="header c5 lastcol" scope="col">Actions</th>
            </tr>
            </thead>
            <tbody>
            <tr class="">
            <td class="cell c0">תכנות מערכות עתירות ביצועים - שעור קבוצה 02</td>
            <td class="cell c1">סדצקי מרינה</td>
            <td class="cell c2">10-12-2026 10:00</td>
            <td class="cell c3">היברידי  (0)</td>
            <td class="cell c4">120</td>
            <td class="cell c5 lastcol"><a target="_blank" href="https://us02web.zoom.us/j/85660934732?pwd=exuv0wgQoI7HnQYLhtm6FUNgnOlw0L.1">Join</a></td>
            </tr>
            <tr class="">
            <td class="cell c0">תכנות מערכות עתירות ביצועים - שעור קבוצה 01</td>
            <td class="cell c1">סדצקי מרינה</td>
            <td class="cell c2">10-12-2026 16:00</td>
            <td class="cell c3">היברידי  (0)</td>
            <td class="cell c4">120</td>
            <td class="cell c5 lastcol"><a target="_blank" href="https://us02web.zoom.us/j/86289037181?pwd=3gvsDpNKgl2WCeRCf5Fyha88tAZaQD.1">Join</a></td>
            </tr>
            <tr class="lastrow">
            <td class="cell c0">תכנות מערכות עתירות ביצועים - שעור קבוצה 03</td>
            <td class="cell c1">סדצקי מרינה</td>
            <td class="cell c2">10-12-2026 18:00</td>
            <td class="cell c3">היברידי  (0)</td>
            <td class="cell c4">120</td>
            <td class="cell c5 lastcol"><a target="_blank" href="https://us02web.zoom.us/j/81240473167?pwd=3uoRm42sfYa2aVSjCMeA8KvrsKcUh1.1">Join</a></td>
            </tr>
            </tbody>
            </table></div>
            </div>
        </div>
        </body>
        </html>
    """.trimIndent()

    @Test
    fun parseZoomViewPageExtractsAllBguMeetingsAndTimestamps() {
        val parsed = MoodleZoomParsers.parseZoomViewPage(
            html = bguSampleHtml,
            courseId = 68513L,
            cmId = 3378739L,
            fallbackActivityName = "Fallback",
        )

        assertEquals("Zoom Links", parsed.activityName)
        assertEquals(3378739L, parsed.cmId)
        assertEquals(3, parsed.meetings.size)

        val first = parsed.meetings[0]
        assertEquals("תכנות מערכות עתירות ביצועים - שעור קבוצה 02", first.topic)
        assertEquals("סדצקי מרינה", first.host)
        assertEquals("10-12-2026 10:00", first.startTimeText)
        assertEquals("היברידי (0)", first.modeText)
        assertEquals(120, first.durationMinutes)
        assertEquals("https://us02web.zoom.us/j/85660934732?pwd=exuv0wgQoI7HnQYLhtm6FUNgnOlw0L.1", first.joinUrl)

        val expectedCal = Calendar.getInstance(MoodleZoomParsers.BGU_TIMEZONE).apply {
            clear()
            set(2026, Calendar.DECEMBER, 10, 10, 0, 0)
        }
        assertEquals(expectedCal.timeInMillis, first.startTimeEpochMs)

        // All 3 rows must have distinct stable IDs
        assertEquals(3, parsed.meetings.map { it.id }.toSet().size)
    }

    @Test
    fun parseZoomViewPageHandlesEmptyTableAndCopyClipboardFallback() {
        val emptyHtml = """<div id="Meetings"><table class="generaltable"><tbody><tr><td colspan="6">No upcoming meetings</td></tr></tbody></table></div>"""
        val emptyParsed = MoodleZoomParsers.parseZoomViewPage(
            html = emptyHtml,
            courseId = 1L,
            cmId = 2L,
            fallbackActivityName = "קישורי זום",
        )
        assertEquals("קישורי זום", emptyParsed.activityName)
        assertTrue(emptyParsed.meetings.isEmpty())

        val copyFallbackHtml = """
            <div id="Meetings"><table class="generaltable"><tbody>
              <tr>
                <td>הרצאה 1</td>
                <td>פרופ׳ לוי</td>
                <td>15/12/2026 12:30</td>
                <td>מקוון</td>
                <td>90 דק׳</td>
                <td><button class="copylinks" onclick="copyClipboard(event, 'https://bgu.zoom.us/j/99887766554')">Copy</button></td>
              </tr>
            </tbody></table></div>
        """.trimIndent()
        val parsed = MoodleZoomParsers.parseZoomViewPage(copyFallbackHtml, courseId = 1L, cmId = 3L)
        assertEquals(1, parsed.meetings.size)
        assertEquals("https://bgu.zoom.us/j/99887766554", parsed.meetings[0].joinUrl)
        assertEquals(90, parsed.meetings[0].durationMinutes)
        assertTrue(parsed.meetings[0].startTimeEpochMs > 0L)
    }

    @Test
    fun classifyMeetingStateCoversAllLifecycleStates() {
        val startMs = MoodleZoomParsers.parseStartTimeEpochMs("10-12-2026 10:00")
        assertTrue(startMs > 0L)

        // 1 day before -> UPCOMING
        assertEquals(
            ZoomMeetingState.UPCOMING,
            MoodleZoomParsers.classifyMeetingState(startMs, 120, startMs - 24L * 3_600_000L),
        )
        // 3 hours before on same day -> TODAY
        assertEquals(
            ZoomMeetingState.TODAY,
            MoodleZoomParsers.classifyMeetingState(startMs, 120, startMs - 3L * 3_600_000L),
        )
        // 15 minutes before -> STARTING_SOON
        assertEquals(
            ZoomMeetingState.STARTING_SOON,
            MoodleZoomParsers.classifyMeetingState(startMs, 120, startMs - 15L * 60_000L),
        )
        // 30 minutes after start -> LIVE
        assertEquals(
            ZoomMeetingState.LIVE,
            MoodleZoomParsers.classifyMeetingState(startMs, 120, startMs + 30L * 60_000L),
        )
        // 125 minutes after start -> PAST
        assertEquals(
            ZoomMeetingState.PAST,
            MoodleZoomParsers.classifyMeetingState(startMs, 120, startMs + 125L * 60_000L),
        )
        // Missing start -> UNSCHEDULED
        assertEquals(
            ZoomMeetingState.UNSCHEDULED,
            MoodleZoomParsers.classifyMeetingState(0L, 120, startMs),
        )
    }

    @Test
    fun directZoomUrlAndMeetingIdHelpersWorkReliably() {
        assertTrue(MoodleZoomParsers.isDirectZoomUrl("https://us02web.zoom.us/j/85660934732?pwd=abc"))
        assertTrue(MoodleZoomParsers.isDirectZoomUrl("https://bgu-ac-il.zoom.us/j/1234567890"))
        assertTrue(MoodleZoomParsers.isDirectZoomUrl("https://zoom.us/j/123456789"))
        assertFalse(MoodleZoomParsers.isDirectZoomUrl("https://notzoom.us/j/123456789"))
        assertFalse(MoodleZoomParsers.isDirectZoomUrl("https://moodle.bgu.ac.il/moodle/mod/zoom/view.php?id=1"))

        assertEquals("856 6093 4732", MoodleZoomParsers.extractZoomMeetingId("https://us02web.zoom.us/j/85660934732?pwd=abc"))
        assertEquals("123 456 7890", MoodleZoomParsers.extractZoomMeetingId("https://bgu.zoom.us/j/1234567890"))
        assertNull(MoodleZoomParsers.extractZoomMeetingId("https://bgu.zoom.us/my/prof"))

        assertEquals("2h", MoodleZoomParsers.formatDuration(120))
        assertEquals("1h 30m", MoodleZoomParsers.formatDuration(90))
        assertEquals("45m", MoodleZoomParsers.formatDuration(45))
        assertEquals("", MoodleZoomParsers.formatDuration(0))

        assertTrue(
            MoodleZoomParsers.isDirectZoomCourseModule(
                modName = "url",
                name = "Office Hours",
                destinationUrl = "https://bgu.zoom.us/j/1234567890",
                moduleViewUrl = "https://moodle.bgu.ac.il/moodle/mod/url/view.php?id=11",
            ),
        )
        assertTrue(
            MoodleZoomParsers.isDirectZoomCourseModule(
                modName = "url",
                name = "קישור זום לתרגול",
                destinationUrl = null,
                moduleViewUrl = "https://moodle.bgu.ac.il/moodle/mod/url/view.php?id=12",
            ),
        )
        assertFalse(
            MoodleZoomParsers.isDirectZoomCourseModule(
                modName = "zoom",
                name = "Zoom Links",
                destinationUrl = null,
                moduleViewUrl = "https://moodle.bgu.ac.il/moodle/mod/zoom/view.php?id=3378739",
            ),
        )
    }
}
