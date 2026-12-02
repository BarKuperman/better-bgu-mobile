package com.betterbgu.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodleParsersTest {

    @Test
    fun `parses logintoken from BGU Moodle login form`() {
        val html = """
            <!doctype html>
            <html>
            <body>
              <form id="login" action="https://moodle.bgu.ac.il/moodle/login/index.php" method="post">
                <input id="anchor" type="hidden" name="anchor" value="">
                <input type="hidden" name="logintoken" value="AbC123XyZ987TokenValue">
                <input id="username" name="username" type="text">
                <input id="password" name="password" type="password">
              </form>
            </body>
            </html>
        """.trimIndent()

        assertEquals("AbC123XyZ987TokenValue", MoodleParsers.parseLoginToken(html))
        assertTrue(
            MoodleParsers.isGuestOrLoginPage(
                "https://moodle.bgu.ac.il/moodle/login/index.php",
                html,
            ),
        )
    }

    @Test
    fun `detects BGU local mydashboard guest mode vs authenticated page`() {
        val guestHtml = """
            <html>
              <body>
                <div class="logininfo">You are not logged in. (<a href="https://moodle.bgu.ac.il/moodle/login/index.php">Log in</a>)</div>
              </body>
            </html>
        """.trimIndent()

        assertTrue(
            MoodleParsers.isGuestOrLoginPage(
                "https://moodle.bgu.ac.il/moodle/local/mydashboard/",
                guestHtml,
            ),
        )

        val authenticatedHtml = """
            <html>
              <head>
                <script>M.cfg = {"wwwroot":"https:\/\/moodle.bgu.ac.il\/moodle","sesskey":"K9mPq2Rs7T","sessiontimeout":"7200"};</script>
              </head>
              <body>
                <div id="usermenu">
                  <a href="https://moodle.bgu.ac.il/moodle/login/logout.php?sesskey=K9mPq2Rs7T">Log out</a>
                </div>
              </body>
            </html>
        """.trimIndent()

        assertFalse(
            MoodleParsers.isGuestOrLoginPage(
                "https://moodle.bgu.ac.il/moodle/my/",
                authenticatedHtml,
            ),
        )
    }

    @Test
    fun `extracts sesskey from M_cfg and falls back to logout link`() {
        val cfgHtml = """
            <script>
            var M = {};
            M.cfg = {"wwwroot":"https://moodle.bgu.ac.il/moodle","sesskey":"Ab12Cd34Ef","theme":"bguacademi"};
            </script>
        """.trimIndent()
        assertEquals("Ab12Cd34Ef", MoodleParsers.parseSesskey(cfgHtml))

        val fallbackHtml = """
            <html><body>
              <a href="https://moodle.bgu.ac.il/moodle/login/logout.php?sesskey=Zz99Yy88Xx">Log out</a>
            </body></html>
        """.trimIndent()
        assertEquals("Zz99Yy88Xx", MoodleParsers.parseSesskey(fallbackHtml))
    }

    @Test
    fun `parses block_mycourses AJAX JSON including nested coursesteachers JSON string`() {
        val rawJson = """
            [{
              "error": false,
              "data": {
                "courses": [
                  {
                    "id": 68800,
                    "fullname": "Introduction to Data Communications S 1",
                    "shortname": "202.1.3041",
                    "coursecategory": "Computer Science",
                    "viewurl": "https://moodle.bgu.ac.il/moodle/course/view.php?id=68800",
                    "courseimage": "https://moodle.bgu.ac.il/moodle/theme/bguacademi/pix/noimg.jpg",
                    "isfavourite": true,
                    "startdate": 1730000000,
                    "enddate": 0,
                    "visible": true
                  },
                  {
                    "id": 70123,
                    "fullname": "אלגוריתמים מתקדמים - סמסטר א",
                    "shortname": "202.1.4011",
                    "coursecategory": "מדעי המחשב",
                    "viewurl": "https://moodle.bgu.ac.il/moodle/course/view.php?id=70123",
                    "courseimage": "",
                    "isfavourite": false,
                    "startdate": 1730000000,
                    "enddate": 0,
                    "visible": true
                  }
                ],
                "nextoffset": 21,
                "coursesteachers": "[{\"courseid\":\"68800\",\"teachers\":{\"1\":{\"firstname\":\"Michael\",\"lastname\":\"Segal\",\"id\":\"42\",\"roleid\":\"3\"}}},{\"courseid\":\"70123\",\"teachers\":{\"1\":{\"firstname\":\"דנה\",\"lastname\":\"כהן\",\"id\":\"88\",\"roleid\":\"3\"}}}]"
              }
            }]
        """.trimIndent()

        val parsed = MoodleParsers.parseCoursesAjaxResponse(rawJson)
        assertFalse(parsed.isError)
        assertEquals(21, parsed.nextOffset)
        assertEquals(2, parsed.courses.size)

        val first = parsed.courses[0]
        assertEquals(68800L, first.id)
        assertEquals("Introduction to Data Communications S 1", first.fullname)
        assertTrue(first.isFavourite)
        assertEquals(listOf("Michael Segal"), first.teachers)

        val second = parsed.courses[1]
        assertEquals(70123L, second.id)
        assertEquals("אלגוריתמים מתקדמים - סמסטר א", second.fullname)
        assertEquals(listOf("דנה כהן"), second.teachers)
    }

    @Test
    fun `parses standard core_course AJAX fallback JSON without coursesteachers`() {
        val rawJson = """
            [{
              "error": false,
              "data": {
                "courses": [
                  {
                    "id": 55501,
                    "fullname": "Operating Systems",
                    "shortname": "OS-2025",
                    "coursecategory": "CS",
                    "viewurl": "https://moodle.bgu.ac.il/moodle/course/view.php?id=55501",
                    "courseimage": "https://moodle.bgu.ac.il/moodle/pluginfile.php/123/course/overviewfiles/os.png",
                    "isfavourite": false,
                    "startdate": 1720000000,
                    "enddate": 0,
                    "visible": true
                  }
                ],
                "nextoffset": 1
              }
            }]
        """.trimIndent()

        val parsed = MoodleParsers.parseCoursesAjaxResponse(rawJson)
        assertFalse(parsed.isError)
        assertEquals(1, parsed.courses.size)
        assertEquals(55501L, parsed.courses[0].id)
        assertTrue(parsed.courses[0].teachers.isEmpty())
    }

    @Test
    fun `parses videoslist table rows c0-c5, pagination maxPage, and dual=1 flag`() {
        val html = """
            <html>
            <body>
              <table class="generaltable">
                <tbody>
                  <tr>
                    <td class="cell c0">
                      <a href="/moodle/blocks/video/viewvideo.php?id=461348&amp;courseid=68800&amp;type=2">
                        <img src="/moodle/local/video_directory/thumb.php?id=461348" />
                      </a>
                    </td>
                    <td class="cell c1">הרצאה 1 - מבוא לתקשורת נתונים</td>
                    <td class="cell c2">קבוצה 01</td>
                    <td class="cell c3">1:32:15</td>
                    <td class="cell c4">Prof. Segal</td>
                    <td class="cell c5">05-11-2025 14:10:00</td>
                  </tr>
                  <tr>
                    <td class="cell c0">
                      <a href="/moodle/blocks/video/viewvideo.php?id=461399&amp;courseid=68800&amp;type=2&amp;dual=1">
                        <img src="/moodle/local/video_directory/thumb.php?id=461399" />
                        <img src="/moodle/local/video_directory/pix/icondual.png" />
                      </a>
                    </td>
                    <td class="cell c1">Lecture 2 - TCP Congestion Control</td>
                    <td class="cell c2">Group 02</td>
                    <td class="cell c3">58:40</td>
                    <td class="cell c4">Dr. Cohen</td>
                    <td class="cell c5">12-11-2025 16:00:00</td>
                  </tr>
                </tbody>
              </table>
              <nav class="pagination">
                <a href="videoslist.php?courseid=68800&amp;page=0">1</a>
                <a href="videoslist.php?courseid=68800&amp;page=1">2</a>
                <a href="videoslist.php?courseid=68800&amp;page=2">3</a>
              </nav>
            </body>
            </html>
        """.trimIndent()

        val page = MoodleParsers.parseVideosListPage(
            html = html,
            baseUrl = "https://moodle.bgu.ac.il/moodle/blocks/video/videoslist.php?courseid=68800&page=0",
            fallbackCourseId = 68800L,
        )

        assertEquals(2, page.maxPage)
        assertEquals(2, page.lectures.size)

        val l1 = page.lectures[0]
        assertEquals(461348L, l1.id)
        assertEquals(68800L, l1.courseId)
        assertEquals("הרצאה 1 - מבוא לתקשורת נתונים", l1.title)
        assertEquals("קבוצה 01", l1.groupName)
        assertEquals("1:32:15", l1.durationText)
        assertEquals(5535L, l1.durationSeconds)
        assertEquals("Prof. Segal", l1.lecturer)
        assertEquals("05-11-2025 14:10:00", l1.createdDateText)
        assertTrue(l1.createdAtEpochMs > 0L)
        assertEquals("https://moodle.bgu.ac.il/moodle/local/video_directory/thumb.php?id=461348", l1.thumbnailUrl)
        assertFalse(l1.isDualStream)

        val l2 = page.lectures[1]
        assertEquals(461399L, l2.id)
        assertEquals(3520L, l2.durationSeconds)
        assertTrue(l2.isDualStream)
    }

    @Test
    fun `parses single-stream viewvideo MP4 and authenticated subs_php WebVTT tracks`() {
        val html = """
            <html>
            <body>
              <nav aria-label="Breadcrumb">
                <a href="https://moodle.bgu.ac.il/moodle/course/view.php?id=68800">Data Communications</a>
              </nav>
              <section id="region-main">
                <div role="main">
                  <h3>הרצאה 3 - שכבת הקו</h3>
                  <video id="my-player" poster="https://moodle.bgu.ac.il/moodle/local/video_directory/thumb.php?id=461348">
                    <source src="https://dn70lgttucvdk.cloudfront.net/ab/0123456789abcdef0123456789abcdef01234567.mp4" type="video/mp4" />
                    <track
                      label="Hebrew"
                      kind="subtitles"
                      srclang="he"
                      src="https://moodle.bgu.ac.il/moodle/local/video_directory/subs.php?video_id=461348&amp;language=he"
                      default />
                  </video>
                </div>
              </section>
            </body>
            </html>
        """.trimIndent()

        val resolved = MoodleParsers.parseVideoPlaybackPage(
            html = html,
            baseUrl = "https://moodle.bgu.ac.il/moodle/blocks/video/viewvideo.php?id=461348&courseid=68800&type=2",
            videoId = 461348L,
            courseId = 68800L,
        )

        assertNotNull(resolved)
        resolved!!
        assertEquals("הרצאה 3 - שכבת הקו", resolved.title)
        assertEquals("Data Communications", resolved.courseName)
        assertEquals(
            "https://dn70lgttucvdk.cloudfront.net/ab/0123456789abcdef0123456789abcdef01234567.mp4",
            resolved.primaryUrl,
        )
        assertNull(resolved.dualUrl)
        assertFalse(resolved.isHls)
        assertEquals(1, resolved.subtitles.size)
        val sub = resolved.subtitles[0]
        assertEquals("Hebrew", sub.label)
        assertEquals("he", sub.srclang)
        assertEquals(
            "https://moodle.bgu.ac.il/moodle/local/video_directory/subs.php?video_id=461348&language=he",
            sub.src,
        )
        assertTrue(sub.isDefault)
    }

    @Test
    fun `detects HLS m3u8 stream on playback page`() {
        val html = """
            <section id="region-main">
              <div role="main">
                <h3>Recorded Seminar</h3>
                <video id="my-player">
                  <source src="https://cdn.example.edu/hls/lecture_99/master.m3u8" type="application/x-mpegURL" />
                </video>
              </div>
            </section>
        """.trimIndent()

        val resolved = MoodleParsers.parseVideoPlaybackPage(
            html = html,
            baseUrl = "https://moodle.bgu.ac.il/moodle/blocks/video/viewvideo.php?id=99&courseid=1&type=2",
            videoId = 99L,
            courseId = 1L,
        )

        assertNotNull(resolved)
        resolved!!
        assertEquals("https://cdn.example.edu/hls/lecture_99/master.m3u8", resolved.primaryUrl)
        assertTrue(resolved.isHls)
        assertFalse(resolved.isDualStream)
    }

    @Test
    fun `parses dual-stream player-base and player-dual sources`() {
        val html = """
            <section id="region-main">
              <div role="main">
                <h3>Dual Camera Lecture 5</h3>
                <div class="dual-resize-container">
                  <video id="player-base" poster="https://moodle.bgu.ac.il/moodle/local/video_directory/thumb.php?id=500">
                    <source src="https://dn70lgttucvdk.cloudfront.net/aa/1111111111111111111111111111111111111111.mp4" type="video/mp4" />
                    <track label="Hebrew" kind="subtitles" srclang="he" src="https://moodle.bgu.ac.il/moodle/local/video_directory/subs.php?video_id=500&amp;language=he" default />
                  </video>
                  <video id="player-dual">
                    <source src="https://dn70lgttucvdk.cloudfront.net/bb/2222222222222222222222222222222222222222.mp4" type="video/mp4" />
                  </video>
                </div>
              </div>
            </section>
        """.trimIndent()

        val resolved = MoodleParsers.parseVideoPlaybackPage(
            html = html,
            baseUrl = "https://moodle.bgu.ac.il/moodle/blocks/video/viewvideo.php?id=500&courseid=68800&type=2&dual=1",
            videoId = 500L,
            courseId = 68800L,
        )

        assertNotNull(resolved)
        resolved!!
        assertTrue(resolved.isDualStream)
        assertEquals(
            "https://dn70lgttucvdk.cloudfront.net/aa/1111111111111111111111111111111111111111.mp4",
            resolved.primaryUrl,
        )
        assertEquals(
            "https://dn70lgttucvdk.cloudfront.net/bb/2222222222222222222222222222222222222222.mp4",
            resolved.dualUrl,
        )
        assertEquals(1, resolved.subtitles.size)
    }

    @Test
    fun `handles malformed, empty, and array-formatted coursesteachers defensively`() {
        val malformedJson = """
            [{"error":false,"data":{"courses":[{"id":1,"fullname":"Course A","shortname":"A","coursecategory":"","viewurl":"","courseimage":"","isfavourite":false,"startdate":0,"enddate":0,"visible":true}],"nextoffset":1,"coursesteachers":"{not valid json"}}]
        """.trimIndent()
        val parsedMalformed = MoodleParsers.parseCoursesAjaxResponse(malformedJson)
        assertFalse(parsedMalformed.isError)
        assertTrue(parsedMalformed.courses[0].teachers.isEmpty())

        val arrayTeachersJson = """
            [{"error":false,"data":{"courses":[{"id":2,"fullname":"Course B","shortname":"B","coursecategory":"","viewurl":"","courseimage":"","isfavourite":false,"startdate":0,"enddate":0,"visible":true}],"nextoffset":1,"coursesteachers":"[{\"courseid\":2,\"teachers\":[{\"firstname\":\"Alice\",\"lastname\":\"Smith\"},{\"firstname\":\"Bob\",\"lastname\":\"Jones\"}]}]"}}]
        """.trimIndent()
        val parsedArray = MoodleParsers.parseCoursesAjaxResponse(arrayTeachersJson)
        assertEquals(listOf("Alice Smith", "Bob Jones"), parsedArray.courses[0].teachers)
    }

    @Test
    fun `classifies AJAX auth errors separately from non-auth Moodle errors`() {
        val authErrJson = """[{"error":true,"exception":{"errorcode":"servicerequireslogin","message":"You are not logged in"}}]"""
        val authResp = MoodleParsers.parseCoursesAjaxResponse(authErrJson)
        assertTrue(authResp.isError)
        assertTrue(authResp.isAuthError)

        val otherErrJson = """[{"error":true,"exception":{"errorcode":"dmlreadexception","message":"DB error"}}]"""
        val otherResp = MoodleParsers.parseCoursesAjaxResponse(otherErrJson)
        assertTrue(otherResp.isError)
        assertFalse(otherResp.isAuthError)
    }

    @Test
    fun `falls back to inline script CloudFront MP4 and HLS URLs and deduplicates tracks`() {
        val scriptMp4Html = """
            <html><body>
              <div id="region-main"><h3>Script Video</h3></div>
              <script>
                var playerConfig = { file: "https://dn70lgttucvdk.cloudfront.net/ff/abcdef0123456789abcdef0123456789abcdef01.mp4" };
              </script>
              <video>
                <track label="Hebrew" srclang="he" src="/moodle/local/video_directory/subs.php?video_id=77&amp;language=he" default />
                <track label="Hebrew" srclang="he" src="/moodle/local/video_directory/subs.php?video_id=77&amp;language=he" />
              </video>
            </body></html>
        """.trimIndent()

        val resolved = MoodleParsers.parseVideoPlaybackPage(
            html = scriptMp4Html,
            baseUrl = "https://moodle.bgu.ac.il/moodle/blocks/video/viewvideo.php?id=77&courseid=1",
            videoId = 77L,
            courseId = 1L,
        )
        assertNotNull(resolved)
        resolved!!
        assertEquals(
            "https://dn70lgttucvdk.cloudfront.net/ff/abcdef0123456789abcdef0123456789abcdef01.mp4",
            resolved.primaryUrl,
        )
        assertFalse(resolved.isHls)
        assertEquals(1, resolved.subtitles.size)
        assertEquals(
            "https://moodle.bgu.ac.il/moodle/local/video_directory/subs.php?video_id=77&language=he",
            resolved.subtitles[0].src,
        )

        val scriptHlsHtml = """
            <html><body>
              <div id="region-main"><h3>Script HLS</h3></div>
              <script>const src = "https://stream.bgu.ac.il/vod/playlist.m3u8?token=abc";</script>
            </body></html>
        """.trimIndent()
        val resolvedHls = MoodleParsers.parseVideoPlaybackPage(
            html = scriptHlsHtml,
            baseUrl = "https://moodle.bgu.ac.il/moodle/blocks/video/viewvideo.php?id=78&courseid=1",
            videoId = 78L,
            courseId = 1L,
        )
        assertNotNull(resolvedHls)
        assertTrue(resolvedHls!!.isHls)
        assertEquals("https://stream.bgu.ac.il/vod/playlist.m3u8?token=abc", resolvedHls.primaryUrl)
    }

    @Test
    fun `extracts login error alerts and handles duration and date edge cases`() {
        val errHtml = """<div class="loginerrors"><div class="alert alert-danger">Invalid login, please try again</div></div>"""
        assertEquals("Invalid login, please try again", MoodleParsers.extractLoginError(errHtml))
        assertNull(MoodleParsers.extractLoginError("<html><body><form id='login'></form></body></html>"))

        assertEquals(0L, MoodleParsers.parseDurationToSeconds(""))
        assertEquals(0L, MoodleParsers.parseDurationToSeconds("unknown"))
        assertEquals(90L, MoodleParsers.parseDurationToSeconds("1:30"))
        assertEquals(3661L, MoodleParsers.parseDurationToSeconds("1:01:01"))

        assertEquals(0L, MoodleParsers.parseBguDateToEpochMs(""))
        assertEquals(0L, MoodleParsers.parseBguDateToEpochMs("not-a-date"))
        assertTrue(MoodleParsers.parseBguDateToEpochMs("05/11/2025 14:10:00") > 0L)
        assertTrue(
            MoodleParsers.parseBguDateToEpochMs("12-11-2025 16:00:00") >
                MoodleParsers.parseBguDateToEpochMs("05-11-2025 14:10:00"),
        )
    }
}

