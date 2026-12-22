package com.betterbgu.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodleAnnouncementParsersTest {

    @Test
    fun `parses login token JSON success and error responses`() {
        val (token, err) = MoodleAnnouncementParsers.parseMobileTokenResponse(
            """{"token":"abc123def456","privatetoken":"priv999"}""",
        )
        assertEquals("abc123def456", token)
        assertNull(err)

        val (badToken, badErr) = MoodleAnnouncementParsers.parseMobileTokenResponse(
            """{"error":"Invalid login","errorcode":"invalidlogin"}""",
        )
        assertNull(badToken)
        assertNotNull(badErr)
        assertEquals("invalidlogin", badErr!!.errorCode)
    }

    @Test
    fun `parses mod_forum_get_forums_by_courses JSON and identifies news forum`() {
        val raw = """
            [
              {
                "id": 101,
                "course": 68800,
                "type": "news",
                "name": "הודעות",
                "cmid": 55001,
                "numdiscussions": 7,
                "timemodified": 1763200000
              },
              {
                "id": 102,
                "course": 68800,
                "type": "general",
                "name": "Q&A Forum",
                "cmid": 55002,
                "numdiscussions": 12,
                "timemodified": 1763200500
              }
            ]
        """.trimIndent()

        val forums = MoodleAnnouncementParsers.parseForumsByCoursesJson(raw)
        assertEquals(2, forums.size)
        assertTrue(forums[0].isNewsForum)
        assertEquals(101L, forums[0].forumId)
        assertEquals(55001L, forums[0].cmId)
        assertEquals(7, forums[0].numDiscussions)
        assertFalse(forums[1].isNewsForum)
    }

    @Test
    fun `parses mod_forum_get_forum_discussions JSON with full HTML body and attachments`() {
        val raw = """
            {
              "discussions": [
                {
                  "id": 9001,
                  "discussion": 8001,
                  "subject": "שינוי מועד בוחן אמצע",
                  "message": "<p>שלום לכולם, <strong>הבוחן נדחה</strong> ליום שני.</p><p><a href=\"https://bgu.ac.il\">פרטים נוספים</a></p>",
                  "userfullname": "Prof. Michael Segal",
                  "userpictureurl": "https://moodle.bgu.ac.il/moodle/theme/image.php/u1",
                  "created": 1763200000,
                  "timemodified": 1763201000,
                  "numreplies": 2,
                  "pinned": true,
                  "locked": false,
                  "attachments": [
                    {
                      "filename": "midterm_syllabus.pdf",
                      "filesize": 245760,
                      "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/123/mod_forum/attachment/9001/midterm_syllabus.pdf",
                      "mimetype": "application/pdf"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val items = MoodleAnnouncementParsers.parseForumDiscussionsJson(
            rawJson = raw,
            courseId = 68800L,
            forumId = 101L,
            forumCmId = 55001L,
            baseUrl = "https://moodle.bgu.ac.il/moodle",
        )
        assertEquals(1, items.size)
        val item = items[0]
        assertEquals(8001L, item.discussionId)
        assertEquals("שינוי מועד בוחן אמצע", item.subject)
        assertEquals("Prof. Michael Segal", item.authorName)
        assertTrue(item.isPinned)
        assertEquals(2, item.replyCount)
        assertEquals(1763200000_000L, item.createdAtEpochMs)
        assertTrue(item.bodyHtml.orEmpty().contains("הבוחן נדחה"))
        assertTrue(item.bodyPreview.contains("שלום לכולם"))
        assertEquals(1, item.attachments.size)
        assertEquals("midterm_syllabus.pdf", item.attachments[0].filename)
        assertEquals("application/pdf", item.attachments[0].mimeType)
    }

    @Test
    fun `parses mod_forum_get_discussion_posts JSON skipping root post and sorting replies`() {
        val raw = """
            {
              "posts": [
                {
                  "id": 1,
                  "hasparent": false,
                  "parentid": 0,
                  "subject": "Root",
                  "message": "<p>Main body</p>",
                  "timecreated": 1763200000,
                  "author": {"fullname": "Prof A"}
                },
                {
                  "id": 3,
                  "hasparent": true,
                  "parentid": 1,
                  "subject": "Re: Root",
                  "message": "<p>Second reply</p>",
                  "timecreated": 1763205000,
                  "author": {"fullname": "TA B"}
                },
                {
                  "id": 2,
                  "hasparent": true,
                  "parentid": 1,
                  "subject": "Re: Root",
                  "message": "<p>First reply</p>",
                  "timecreated": 1763202000,
                  "author": {"fullname": "Prof A"}
                }
              ]
            }
        """.trimIndent()

        val replies = MoodleAnnouncementParsers.parseDiscussionPostsJson(raw)
        assertEquals(2, replies.size)
        assertEquals(listOf(2L, 3L), replies.map { it.postId })
        assertEquals("Prof A", replies[0].authorName)
        assertEquals("TA B", replies[1].authorName)
    }

    @Test
    fun `discovers Hebrew and English announcements forum cmid from course HTML`() {
        val hebrewCourseHtml = """
            <ul class="topics">
              <li id="section-0" class="section main">
                <ul>
                  <li class="activity modtype_forum">
                    <a href="/moodle/mod/forum/view.php?id=77123">הודעות</a>
                  </li>
                </ul>
              </li>
            </ul>
        """.trimIndent()
        assertEquals(
            77123L,
            MoodleAnnouncementParsers.parseAnnouncementsForumCmIdFromCourseHtml(
                hebrewCourseHtml,
                "https://moodle.bgu.ac.il/moodle/course/view.php?id=68800",
            ),
        )

        val newsBlockFallbackHtml = """
            <aside class="block_news_items">
              <a href="https://moodle.bgu.ac.il/moodle/mod/forum/view.php?id=88999">Older topics...</a>
            </aside>
        """.trimIndent()
        assertEquals(
            88999L,
            MoodleAnnouncementParsers.parseAnnouncementsForumCmIdFromCourseHtml(
                newsBlockFallbackHtml,
                "https://moodle.bgu.ac.il/moodle/course/view.php?id=68800",
            ),
        )

        assertNull(
            MoodleAnnouncementParsers.parseAnnouncementsForumCmIdFromCourseHtml(
                "<html><body>No forums here</body></html>",
                "https://moodle.bgu.ac.il/moodle/course/view.php?id=68800",
            ),
        )
    }

    @Test
    fun `parses Boost mod_forum HTML discussion table and discuss_php detail fallback`() {
        val listHtml = """
            <table class="table discussion-list">
              <tbody>
                <tr class="discussion pinned">
                  <th class="topic"><a href="/moodle/mod/forum/discuss.php?d=4401" title="הודעה חשובה">הודעה חשובה</a></th>
                  <td class="author"><div class="author-info"><div class="text-truncate">Dr. Dana</div></div></td>
                  <td class="created"><time datetime="2025-11-18T10:30:00+02:00">18/11/2025</time></td>
                  <td class="replies"><a href="#">3</a></td>
                </tr>
              </tbody>
            </table>
        """.trimIndent()

        val list = MoodleAnnouncementParsers.parseForumDiscussionsHtml(
            html = listHtml,
            baseUrl = "https://moodle.bgu.ac.il/moodle/mod/forum/view.php?id=77123",
            courseId = 68800L,
            forumCmId = 77123L,
        )
        assertEquals(1, list.size)
        assertEquals(4401L, list[0].discussionId)
        assertEquals("הודעה חשובה", list[0].subject)
        assertEquals("Dr. Dana", list[0].authorName)
        assertTrue(list[0].isPinned)
        assertEquals(3, list[0].replyCount)
        assertTrue(list[0].createdAtEpochMs > 0L)

        val detailHtml = """
            <article class="forum-post-container" data-post-id="100">
              <div class="post-content-container"><p>Main announcement body</p></div>
              <div class="attachments"><a href="/moodle/pluginfile.php/1/mod_forum/attachment/100/hw1.pdf">hw1.pdf</a></div>
            </article>
            <article class="forum-post-container" data-post-id="101">
              <header><a href="/moodle/user/view.php?id=5">TA Guy</a><time datetime="2025-11-18T12:00:00Z">18/11</time></header>
              <div class="post-content-container"><p>Clarification reply</p></div>
            </article>
        """.trimIndent()

        val detail = MoodleAnnouncementParsers.parseDiscussionDetailHtml(
            html = detailHtml,
            baseUrl = "https://moodle.bgu.ac.il/moodle/mod/forum/discuss.php?d=4401",
            discussionId = 4401L,
        )
        assertTrue(detail.bodyHtml.orEmpty().contains("Main announcement body"))
        assertEquals(1, detail.attachments.size)
        assertEquals("hw1.pdf", detail.attachments[0].filename)
        assertEquals(1, detail.replies.size)
        assertEquals("TA Guy", detail.replies[0].authorName)
    }

    @Test
    fun `parses HTML blocks with headings, lists, links, images, and strips scripts`() {
        val html = """
            <script>alert('xss')</script>
            <h2>Update</h2>
            <p>Check <a href="https://bgu.ac.il/exam">exam room</a> and <strong>bring ID</strong>.</p>
            <ul><li>Room 34/101</li><li>09:00 AM</li></ul>
            <img src="https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/1/img.png" alt="map" />
        """.trimIndent()

        val blocks = MoodleAnnouncementParsers.parseHtmlBlocks(html)
        assertTrue(blocks.any { it is HtmlBlock.Heading })
        assertTrue(blocks.any { it is HtmlBlock.Paragraph && it.spans.any { s -> s is HtmlInlineSpan.Link } })
        assertTrue(blocks.any { it is HtmlBlock.BulletItem && it.prefix == "•" })
        assertTrue(blocks.any { it is HtmlBlock.Image && it.url.endsWith("img.png") })

        val preview = MoodleAnnouncementParsers.extractPlainPreview(html)
        assertFalse(preview.contains("alert"))
        assertTrue(preview.contains("Update"))
    }

    @Test
    fun `auto-links bare URLs, www links, and email addresses while stripping trailing punctuation`() {
        val html = """
            <p>Join Zoom at https://bgu-ac-il.zoom.us/j/1234567890, see www.bgu.ac.il/exams. Or email prof.seg@bgu.ac.il!</p>
            <p><strong>Important: <a href="mailto:ta@bgu.ac.il">Contact TA</a></strong> and visit (https://moodle.bgu.ac.il/moodle).</p>
        """.trimIndent()

        val blocks = MoodleAnnouncementParsers.parseHtmlBlocks(html)
        val links = blocks
            .filterIsInstance<HtmlBlock.Paragraph>()
            .flatMap { it.spans }
            .filterIsInstance<HtmlInlineSpan.Link>()

        assertEquals(
            listOf(
                "https://bgu-ac-il.zoom.us/j/1234567890",
                "https://www.bgu.ac.il/exams",
                "mailto:prof.seg@bgu.ac.il",
                "mailto:ta@bgu.ac.il",
                "https://moodle.bgu.ac.il/moodle",
            ),
            links.map { it.url },
        )
        assertEquals("Contact TA", links[3].text)
        assertEquals("prof.seg@bgu.ac.il", links[2].text)

        val firstParaText = (blocks[0] as HtmlBlock.Paragraph).spans.joinToString("") { span ->
            when (span) {
                is HtmlInlineSpan.Plain -> span.text
                is HtmlInlineSpan.Bold -> span.text
                is HtmlInlineSpan.Italic -> span.text
                is HtmlInlineSpan.Code -> span.text
                is HtmlInlineSpan.Link -> span.text
            }
        }
        assertTrue(firstParaText.contains("1234567890, see"))
        assertTrue(firstParaText.contains("exams. Or"))
        assertTrue(firstParaText.endsWith("prof.seg@bgu.ac.il!"))
    }

    @Test
    fun `parses forum intro preview, nested reply parentPostId, and non-news course forums HTML fallback`() {
        val forumsJson = """
            [
              {
                "id": 201,
                "course": 68800,
                "type": "general",
                "name": "פורום שאלות כללי",
                "cmid": 55010,
                "intro": "<p>שאלו כאן שאלות על <strong>תרגילי הבית</strong></p>",
                "numdiscussions": 14,
                "timemodified": 1763200100
              }
            ]
        """.trimIndent()
        val parsedForums = MoodleAnnouncementParsers.parseForumsByCoursesJson(forumsJson)
        assertEquals(1, parsedForums.size)
        assertFalse(parsedForums[0].isNewsForum)
        assertTrue(parsedForums[0].introPreview.contains("תרגילי הבית"))

        val nestedPostsJson = """
            {
              "posts": [
                {"id": 10, "hasparent": false, "parentid": 0, "subject": "Root", "message": "<p>Q</p>", "timecreated": 1000, "author": {"fullname": "Student"}},
                {"id": 11, "hasparent": true, "parentid": 10, "subject": "Re: Root", "message": "<p>A</p>", "timecreated": 2000, "author": {"fullname": "TA"}},
                {"id": 12, "hasparent": true, "parentid": 11, "subject": "Re: Root", "message": "<p>Thanks</p>", "timecreated": 3000, "author": {"fullname": "Student"}}
              ]
            }
        """.trimIndent()
        val replies = MoodleAnnouncementParsers.parseDiscussionPostsJson(nestedPostsJson)
        assertEquals(2, replies.size)
        assertEquals(10L, replies[0].parentPostId)
        assertEquals(11L, replies[1].parentPostId)

        val courseHtml = """
            <ul class="topics">
              <li id="section-0" class="section main">
                <ul>
                  <li class="activity modtype_forum"><a href="/moodle/mod/forum/view.php?id=7001"><span class="instancename">הודעות<span class="accesshide"> Forum</span></span></a></li>
                  <li class="activity modtype_forum"><a href="/moodle/mod/forum/view.php?id=7002"><span class="instancename">פורום שאלות<span class="accesshide"> Forum</span></span></a></li>
                  <li class="activity modtype_forum"><a href="/moodle/mod/forum/view.php?id=7003"><span class="instancename">HW1 Discussion</span></a></li>
                </ul>
              </li>
            </ul>
        """.trimIndent()
        val htmlForums = MoodleAnnouncementParsers.parseCourseForumsFromHtml(
            html = courseHtml,
            baseUrl = "https://moodle.bgu.ac.il/moodle/course/view.php?id=68800",
            courseId = 68800L,
        )
        assertEquals(2, htmlForums.size)
        assertEquals(listOf(7002L, 7003L), htmlForums.map { it.cmId })
        assertEquals(listOf("פורום שאלות", "HW1 Discussion"), htmlForums.map { it.name })
    }

    @Test
    fun `Boost HTML detail parser does not duplicate inner forumpost or include root post as reply`() {
        val boostHtml = """
            <article class="forum-post-container" data-post-id="100">
              <div class="d-flex border p-2 mb-2 forumpost" data-post-id="100">
                <header><a href="/moodle/user/view.php?id=1">Student A</a></header>
                <div class="post-content-container"><p>Original question text</p></div>
              </div>
              <div data-region="replies-container">
                <article class="forum-post-container" data-post-id="101">
                  <div class="d-flex border p-2 mb-2 forumpost" data-post-id="101">
                    <header><a href="/moodle/user/view.php?id=2">TA B</a></header>
                    <div class="post-content-container"><p>TA answer text</p></div>
                  </div>
                </article>
              </div>
            </article>
        """.trimIndent()

        val detail = MoodleAnnouncementParsers.parseDiscussionDetailHtml(
            html = boostHtml,
            baseUrl = "https://moodle.bgu.ac.il/moodle/mod/forum/discuss.php?d=50",
            discussionId = 50L,
        )

        assertTrue(detail.bodyHtml.orEmpty().contains("Original question text"))
        assertFalse(detail.bodyHtml.orEmpty().contains("TA answer text"))
        assertEquals("Must have exactly 1 reply (never root post or duplicate inner div)", 1, detail.replies.size)
        assertEquals(101L, detail.replies[0].postId)
        assertEquals(100L, detail.replies[0].parentPostId)
        assertEquals("TA B", detail.replies[0].authorName)
        assertTrue(detail.replies[0].bodyHtml.contains("TA answer text"))
    }

    @Test
    fun `parseDiscussionDetailJson extracts root body and excludes root post from replies`() {
        val raw = """
            {
              "posts": [
                {"id": 500, "hasparent": false, "parentid": null, "subject": "Q1", "message": "<p>Root question</p>", "timecreated": 1000, "author": {"fullname": "Student"}},
                {"id": 501, "hasparent": true, "parentid": 500, "subject": "Re: Q1", "message": "<p>Only reply</p>", "timecreated": 2000, "author": {"fullname": "TA"}},
                {"id": 501, "hasparent": true, "parentid": 500, "subject": "Re: Q1", "message": "<p>Only reply</p>", "timecreated": 2000, "author": {"fullname": "TA"}}
              ]
            }
        """.trimIndent()

        val detail = MoodleAnnouncementParsers.parseDiscussionDetailJson(raw)
        assertEquals("<p>Root question</p>", detail.bodyHtml)
        assertEquals(1, detail.replies.size)
        assertEquals(501L, detail.replies[0].postId)
        assertEquals(500L, detail.replies[0].parentPostId)
    }

    @Test
    fun `parses authentic Moodle 4_5 discussion_list mustache HTML with data-timestamp, locked-label, and Boost replies cell`() {
        val html = """
            <table class="table discussion-list generaltable">
              <tbody>
                <tr class="discussion pinned" data-region="discussion-list-item" data-discussionid="8801">
                  <td class="p-0 text-center"></td>
                  <th scope="row" class="topic p-0 align-middle">
                    <div class="p-3 ps-0">
                      <div class="d-flex">
                        <a class="w-100 h-100 d-block" href="/moodle/mod/forum/discuss.php?d=8801" title="שאלה על תרגיל 2">שאלה על תרגיל 2</a>
                      </div>
                      <div>
                        <span class="badge bg-danger text-white rounded" data-region="locked-label" hidden>Locked</span>
                      </div>
                    </div>
                  </th>
                  <td class="author align-middle px-3">
                    <div class="d-flex">
                      <div><img class="rounded-circle userpicture" src="/moodle/pluginfile.php/10/user/icon/f2"></div>
                      <div class="author-info align-middle">
                        <div class="mb-1 line-height-3 text-truncate">Noa Levi</div>
                        <div class="line-height-3">
                          <time id="time-created-8801" datetime="" data-timestamp="1763200000">15 נוב 2025</time>
                        </div>
                      </div>
                    </div>
                  </td>
                  <td class="text-start align-middle px-3">
                    <div class="d-flex">
                      <div class="author-info align-middle">
                        <div class="mb-1 line-height-3 text-truncate">TA Dan</div>
                        <div class="line-height-3">
                          <a href="/moodle/mod/forum/discuss.php?d=8801#p9902">
                            <time id="time-modified-8801" datetime="" data-timestamp="1763286400">16 נוב 2025</time>
                          </a>
                        </div>
                      </div>
                    </div>
                  </td>
                  <td class="p-0 text-center align-middle fit-content px-2">
                    <span>4</span>
                    <span class="lead"><a href="/moodle/mod/forum/discuss.php?d=8801#unread" class="badge">2</a></span>
                  </td>
                </tr>
                <tr class="discussion" data-region="discussion-list-item" data-discussionid="8802">
                  <td class="p-0 text-center"></td>
                  <th scope="row" class="topic p-0 align-middle">
                    <a href="/moodle/mod/forum/discuss.php?d=8802" title="נעול">נעול</a>
                    <span class="badge bg-danger text-white rounded" data-region="locked-label">Locked</span>
                  </th>
                  <td class="author">
                    <div class="author-info">
                      <div class="text-truncate">Prof M</div>
                      <time id="time-created-8802" datetime="" data-timestamp="1763100000">14 נוב 2025</time>
                    </div>
                  </td>
                  <td class="text-start">
                    <time id="time-modified-8802" datetime="" data-timestamp="1763100000">14 נוב 2025</time>
                  </td>
                  <td class="p-0 text-center"><span>0</span></td>
                </tr>
              </tbody>
            </table>
        """.trimIndent()

        val items = MoodleAnnouncementParsers.parseForumDiscussionsHtml(
            html = html,
            baseUrl = "https://moodle.bgu.ac.il/moodle/mod/forum/view.php?id=555",
            courseId = 68800L,
            forumCmId = 555L,
        )

        assertEquals(2, items.size)
        val first = items[0]
        assertEquals(8801L, first.discussionId)
        assertTrue(first.isPinned)
        assertFalse("hidden locked-label must NOT mark thread locked", first.isLocked)
        assertEquals(1763200000_000L, first.createdAtEpochMs)
        assertEquals(1763286400_000L, first.modifiedAtEpochMs)
        assertEquals("Must extract replies count (4) without merging unread badge (2)", 4, first.replyCount)

        val second = items[1]
        assertEquals(8802L, second.discussionId)
        assertTrue("visible locked-label must mark thread locked", second.isLocked)
        assertEquals(0, second.replyCount)
    }

    @Test
    fun `parses authentic Moodle 4_5 post mustache HTML with firstpost last, attachedimages, Boost avatar, Nested-v2, and private reply`() {
        // Simulate flat newest-first order where reply appears BEFORE .firstpost.starter
        val html = """
            <article id="p202" class="forum-post-container mb-2" data-post-id="202">
              <div class="d-flex border p-2 mb-2 forumpost" data-post-id="202">
                <header>
                  <div class="me-2"><img class="rounded-circle w-100" src="/moodle/pluginfile.php/9/user/icon/f1"></div>
                  <h3 data-region-content="forum-post-core-subject">Re: Question</h3>
                  <a href="/moodle/user/view.php?id=7">Prof Private</a>
                  <time id="time-created-202" datetime="" data-timestamp="1763300000">16 נוב 2025</time>
                  <div class="privatereplyinfo">This is a private reply</div>
                </header>
                <div class="post-message" id="post-content-202"><p>Private feedback for you</p></div>
                <div class="attachedimages">
                  <img src="/moodle/pluginfile.php/12/mod_forum/attachment/202/diagram.png" alt="diagram">
                </div>
              </div>
            </article>
            <article id="p201" class="forum-post-container mb-2" data-post-id="201">
              <div class="d-flex border p-2 mb-2 forumpost firstpost starter" data-post-id="201">
                <header><a data-region="author-name" href="/moodle/user/view.php?id=3">Student</a></header>
                <div id="post-content-201" class="post-content-container"><p>Starter root body</p></div>
              </div>
            </article>
        """.trimIndent()

        val detail = MoodleAnnouncementParsers.parseDiscussionDetailHtml(
            html = html,
            baseUrl = "https://moodle.bgu.ac.il/moodle/mod/forum/discuss.php?d=77",
            discussionId = 77L,
        )

        assertEquals("<p>Starter root body</p>", detail.bodyHtml)
        assertEquals(1, detail.replies.size)
        val reply = detail.replies[0]
        assertEquals(202L, reply.postId)
        assertEquals("Prof Private", reply.authorName)
        assertEquals("https://moodle.bgu.ac.il/moodle/pluginfile.php/9/user/icon/f1", reply.authorAvatarUrl)
        assertEquals(1763300000_000L, reply.createdAtEpochMs)
        assertTrue(reply.isPrivateReply)
        assertEquals(1, reply.attachments.size)
        assertEquals("diagram.png", reply.attachments[0].filename)
        assertEquals("image/png", reply.attachments[0].mimeType)
    }

    @Test
    fun `parseDiscussionDetailJson parses isprivatereply and isdeleted flags`() {
        val raw = """
            {
              "posts": [
                {"id": 10, "hasparent": false, "parentid": null, "subject": "Q", "message": "<p>Root</p>", "timecreated": 1000, "author": {"fullname": "S"}},
                {"id": 11, "hasparent": true, "parentid": 10, "subject": "Re: Q", "message": "<p>Private note</p>", "timecreated": 2000, "isprivatereply": true, "isdeleted": false, "author": {"fullname": "Prof"}}
              ]
            }
        """.trimIndent()

        val detail = MoodleAnnouncementParsers.parseDiscussionDetailJson(raw)
        assertEquals(1, detail.replies.size)
        assertTrue(detail.replies[0].isPrivateReply)
        assertFalse(detail.replies[0].isDeleted)
    }

    @Test
    fun `parseHtmlToBlocks parses HTML tables with header row and horizontal dividers`() {
        val html = """
            <p>Grading policy:</p>
            <hr/>
            <table>
              <thead><tr><th>Component</th><th>Weight</th></tr></thead>
              <tbody>
                <tr><td>Final Exam</td><td>70%</td></tr>
                <tr><td>Homework</td><td>30%</td></tr>
              </tbody>
            </table>
        """.trimIndent()

        val blocks = MoodleAnnouncementParsers.parseHtmlBlocks(html, MoodleHttpClient.BASE_URL)
        assertTrue(blocks.any { it is HtmlBlock.Divider })
        val table = blocks.filterIsInstance<HtmlBlock.Table>().single()
        assertTrue(table.hasHeaderRow)
        assertEquals(3, table.rows.size)
        assertEquals(2, table.rows[0].size)
    }

    @Test
    fun `parseHtmlBlocks strips unsafe anchor URI schemes to plain text while keeping web and contact links`() {
        val html = """
            <p>
              <a href="https://bgu.ac.il/course">Valid Web</a>
              <a href="mailto:ta@bgu.ac.il">Email TA</a>
              <a href="tel:+972-8-6461600">Call Office</a>
              <a href="intent://evil/#Intent;end">Fake PDF</a>
              <a href="market://details?id=com.evil.app">Install App</a>
              <a href="javascript:alert(1)">Run Script</a>
              <a href="content://com.betterbgu.app.fileprovider/exam_scans/a.pdf">Local File</a>
              <a href="tel:*#06#">USSD Code</a>
            </p>
        """.trimIndent()

        val blocks = MoodleAnnouncementParsers.parseHtmlBlocks(html, MoodleHttpClient.BASE_URL)
        val paragraph = blocks.filterIsInstance<HtmlBlock.Paragraph>().single()
        val links = paragraph.spans.filterIsInstance<HtmlInlineSpan.Link>()
        val plainText = paragraph.spans.filterIsInstance<HtmlInlineSpan.Plain>().joinToString(" ") { it.text }

        assertEquals(3, links.size)
        assertEquals("https://bgu.ac.il/course", links[0].url)
        assertEquals("mailto:ta@bgu.ac.il", links[1].url)
        assertEquals("tel:+972-8-6461600", links[2].url)
        assertTrue(plainText.contains("Fake PDF"))
        assertTrue(plainText.contains("Install App"))
        assertTrue(plainText.contains("Run Script"))
        assertTrue(plainText.contains("Local File"))
        assertTrue(plainText.contains("USSD Code"))
    }
}
