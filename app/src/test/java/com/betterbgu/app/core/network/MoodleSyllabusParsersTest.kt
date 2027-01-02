package com.betterbgu.app.core.network

import com.betterbgu.app.core.error.AppErrorKind
import com.betterbgu.app.core.error.AppErrorMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MoodleSyllabusParsersTest {

    private val baseUrl = "https://moodle.bgu.ac.il/moodle"

    // -------------------------------------------------------------------------
    // Course page syllabus link discovery (/course/view.php)
    // -------------------------------------------------------------------------

    @Test
    fun parseSyllabusLinkFromCourseHtml_extractsEnglishButtonWithState() {
        val html = """
            <html><body class="path-course-view">
              <div class="page-context-header d-flex flex-column">
                <div class="page-header-headings"><h1 class="h2">Introduction to Data Communications S 1</h1></div>
                <a target="_blank" href="https://moodle.bgu.ac.il/moodle/local/syllabus_creator/syllabus_view.php?id=1354&amp;preview=1&amp;state=2">
                  <button><span>Course Syllabus</span></button>
                </a>
              </div>
              <section id="region-main"><div class="course-content"></div></section>
            </body></html>
        """.trimIndent()

        val link = MoodleSyllabusParsers.parseSyllabusLinkFromCourseHtml(html, baseUrl)
        assertNotNull(link)
        assertEquals(1354L, link!!.syllabusId)
        assertEquals(SyllabusLanguageState.ENGLISH, link.defaultLanguageState)
        assertEquals(
            "https://moodle.bgu.ac.il/moodle/local/syllabus_creator/syllabus_view.php?id=1354&preview=1&state=2",
            link.url,
        )
    }

    @Test
    fun parseSyllabusLinkFromCourseHtml_extractsLinkWithoutStateParamAndRelativeUrl() {
        val html = """
            <html><body class="path-course-view">
              <div class="page-context-header">
                <a href="/moodle/local/syllabus_creator/syllabus_view.php?id=899&amp;preview=1">סילבוס הקורס</a>
              </div>
            </body></html>
        """.trimIndent()

        val link = MoodleSyllabusParsers.parseSyllabusLinkFromCourseHtml(html, baseUrl)
        assertNotNull(link)
        assertEquals(899L, link!!.syllabusId)
        assertEquals(SyllabusLanguageState.UNKNOWN, link.defaultLanguageState)
        assertEquals(
            "https://moodle.bgu.ac.il/moodle/local/syllabus_creator/syllabus_view.php?id=899&preview=1",
            link.url,
        )
    }

    @Test
    fun parseSyllabusLinkFromCourseHtml_returnsNullForValidCoursePageWithoutSyllabus() {
        val html = """
            <html><body class="path-course-view">
              <div class="page-context-header"><h1>Seminar Course</h1></div>
              <section id="region-main"><div class="course-content"><ul><li>Topic 1</li></ul></div></section>
            </body></html>
        """.trimIndent()

        val link = MoodleSyllabusParsers.parseSyllabusLinkFromCourseHtml(html, baseUrl)
        assertNull(link)
    }

    @Test
    fun parseSyllabusLinkFromCourseHtml_rejectsCrossOriginSyllabusLink() {
        val html = """
            <html><body class="path-course-view">
              <div class="page-context-header">
                <a href="https://evil.example/moodle/local/syllabus_creator/syllabus_view.php?id=1354&amp;preview=1&amp;state=2">Fake</a>
              </div>
            </body></html>
        """.trimIndent()

        val link = MoodleSyllabusParsers.parseSyllabusLinkFromCourseHtml(html, baseUrl)
        assertNull(link)
    }

    @Test
    fun parseSyllabusLinkFromCourseHtml_throwsOnMalformedNonCourseHtml() {
        assertThrowsParseException("invalid_course_page") {
            MoodleSyllabusParsers.parseSyllabusLinkFromCourseHtml(
                "<html><body><div>Something completely unrelated</div></body></html>",
                baseUrl,
            )
        }
    }

    @Test
    fun parseSyllabusLinkFromCourseHtml_throwsOnMoodleFatalErrorPage() {
        val html = """
            <html><body>
              <div data-rel="fatalerror" class="errormessage">Can not find data record in database table course.</div>
            </body></html>
        """.trimIndent()
        assertThrowsParseException("course_fatal_error") {
            MoodleSyllabusParsers.parseSyllabusLinkFromCourseHtml(html, baseUrl)
        }
    }

    @Test
    fun parseSyllabusLinkFromCourseHtml_throwsOnEmptyResponse() {
        assertThrowsParseException("empty_course_page") {
            MoodleSyllabusParsers.parseSyllabusLinkFromCourseHtml("   ", baseUrl)
        }
    }

    // -------------------------------------------------------------------------
    // English syllabus page parsing (based on id=1354)
    // -------------------------------------------------------------------------

    @Test
    fun parseSyllabusPageHtml_parsesEnglishSyllabusWithAll8BlocksAndHiddenColumns() {
        val url = "$baseUrl/local/syllabus_creator/syllabus_view.php?id=1354&preview=1&state=2"
        val parsed = MoodleSyllabusParsers.parseSyllabusPageHtml(englishSyllabusSampleHtml(), url, baseUrl)

        assertEquals(1354L, parsed.syllabusId)
        assertEquals(SyllabusLanguageState.ENGLISH, parsed.languageState)
        assertFalse(parsed.isRtl)
        assertEquals("Introduction to Data Communications", parsed.title)
        assertEquals("מבוא לתקשורת נתונים", parsed.titleHe)
        assertEquals("Introduction to Data Communications", parsed.titleEn)
        assertEquals("0-237.1.3041", parsed.courseNumber)
        assertEquals("2027", parsed.academicYear)
        assertEquals("Fall", parsed.semester)
        assertEquals("B.A/B.Sc", parsed.degreeLevel)
        assertEquals("3.5", parsed.credits)
        assertEquals("4", parsed.hours)
        assertEquals("56", parsed.passingGrade)
        assertEquals("5.25", parsed.ects)
        assertEquals(2, parsed.availableLanguages.size)
        assertEquals(SyllabusLanguageState.HEBREW, parsed.availableLanguages[0].state)
        assertEquals(SyllabusLanguageState.ENGLISH, parsed.availableLanguages[1].state)
        assertNull(parsed.languageUnavailableMessage)

        assertEquals(
            listOf(
                "course_info",
                "course_staff",
                "description",
                "learn_outcome",
                "manner_sessment",
                "requirements",
                "study_subject",
                "bibliography",
            ),
            parsed.blocks.map { it.type },
        )

        // course_info skips .course-detail.hidden and parses <ul> lists
        val infoBlock = parsed.blocks[0]
        assertTrue(infoBlock.details.none { it.key == "hidden" })
        val structure = infoBlock.details.first { it.key == "course_structure" }
        assertEquals(
            listOf("Lecture - 3 Hours, 3.00 Credits", "Exercise - 1 Hours, 0.50 Credits"),
            structure.values,
        )

        // course_staff parses groups and skips .titles header row
        val staffBlock = parsed.blocks[1]
        assertEquals(3, staffBlock.staffGroupOptions.size)
        assertEquals(2, staffBlock.staffSessions.size)
        assertEquals("Prof. Y. OREN", staffBlock.staffSessions[0].name)
        assertEquals("yos@bgu.ac.il", staffBlock.staffSessions[0].email)
        assertEquals("Lecture", staffBlock.staffSessions[0].roleType)
        assertEquals("1", staffBlock.staffSessions[0].mainGroupId)
        assertEquals("Hybrid", staffBlock.staffSessions[0].instructionMode)
        assertEquals("[26] Kreitman Building, room 6", staffBlock.staffSessions[0].location)
        assertEquals("Sunday 13:00-16:00", staffBlock.staffSessions[0].schedule)
        assertNull(staffBlock.staffSessions[0].officeHours)

        // Evaluation methods
        val evalBlock = parsed.blocks[4]
        assertEquals(100, evalBlock.evaluationTotalWeight)
        assertEquals(4, evalBlock.evaluationItems.size)
        assertEquals(60.0, evalBlock.evaluationItems[0].weightPercent!!, 0.001)
        assertEquals("Midterm", evalBlock.evaluationItems[1].comment)
        assertEquals("Participation Bonus", evalBlock.evaluationItems[3].comment)

        // Outline hides .hidden columns (col_date, col_model, col_bib, col_other)
        val outlineBlock = parsed.blocks[6]
        assertNull(outlineBlock.outlineDateLabel)
        assertNull(outlineBlock.outlineFormatLabel)
        assertNull(outlineBlock.outlineReadingsLabel)
        assertNull(outlineBlock.outlineCustomColumnLabel)
        assertEquals(2, outlineBlock.outlineRows.size)
        assertNull(outlineBlock.outlineRows[0].lessonFormat)
        assertTrue(outlineBlock.outlineRows[0].subject.startsWith("Introduction: Internet structure"))

        // Bibliography
        val bibBlock = parsed.blocks[7]
        assertEquals(1, bibBlock.bibliographyItems.size)
        assertFalse(bibBlock.bibliographyItems[0].isHeading)
        assertTrue(bibBlock.bibliographyItems[0].text.contains("Kurose J. (2005)"))
    }

    // -------------------------------------------------------------------------
    // Hebrew syllabus parsing (based on id=899 + live 900-915 edge cases)
    // -------------------------------------------------------------------------

    @Test
    fun parseSyllabusPageHtml_parsesHebrewSyllabusWithFreeTextBonusCustomColHeadingsAndLinks() {
        val url = "$baseUrl/local/syllabus_creator/syllabus_view.php?id=899&preview=1" // intentionally no state= param
        val parsed = MoodleSyllabusParsers.parseSyllabusPageHtml(hebrewSyllabusSampleHtml(), url, baseUrl)

        assertEquals(899L, parsed.syllabusId)
        assertEquals(SyllabusLanguageState.HEBREW, parsed.languageState)
        assertTrue(parsed.isRtl)
        assertEquals("הנדסת איכות תוכנה", parsed.title)
        assertEquals("תשפ\"ז", parsed.academicYear)
        assertEquals("2027", parsed.foreignYear)
        assertEquals("א", parsed.semester)
        assertEquals("3.5", parsed.credits)

        // Includes free_text at exact dynamic order position
        assertEquals(
            listOf(
                "course_info",
                "course_staff",
                "description",
                "free_text",
                "manner_sessment",
                "study_subject",
                "bibliography",
            ),
            parsed.blocks.map { it.type },
        )

        // Staff office hours populated
        val staff = parsed.blocks[1].staffSessions.first()
        assertEquals("בזום בקביעה מראש", staff.officeHours)

        // free_text preserves line breaks
        val freeText = parsed.blocks[3]
        assertEquals("קורסי קדם", freeText.title)
        assertTrue(freeText.textBody!!.contains("הנדסת תוכנה:\n- 202-12031: תכנות מערכות"))

        // Evaluation handles non-numeric 'ללא' bonus row cleanly
        val eval = parsed.blocks[4]
        assertEquals(3, eval.evaluationItems.size)
        assertEquals(30.0, eval.evaluationItems[0].weightPercent!!, 0.001)
        assertEquals(70.0, eval.evaluationItems[1].weightPercent!!, 0.001)
        assertEquals("בונוס", eval.evaluationItems[2].name)
        assertEquals("ללא", eval.evaluationItems[2].weightText)
        assertNull(eval.evaluationItems[2].weightPercent)
        assertTrue(eval.evaluationItems[2].comment!!.contains("5 נקודות בונוס"))

        // Outline shows visible custom column ('תרגול'), date, multiple readings, skips '--------' dashes
        val outline = parsed.blocks[5]
        assertEquals("תאריך", outline.outlineDateLabel)
        assertEquals("מקורות לשיעור", outline.outlineReadingsLabel)
        assertEquals("תרגול", outline.outlineCustomColumnLabel)
        assertNull(outline.outlineFormatLabel) // col_model had hidden
        assertEquals(2, outline.outlineRows.size)
        assertNull(outline.outlineRows[0].customValue) // '--------' stripped
        assertEquals("UT – intro", outline.outlineRows[1].customValue)
        assertEquals("21.10.2026", outline.outlineRows[1].dateText)
        assertEquals(2, outline.outlineRows[1].readings.size)
        assertTrue(outline.outlineRows[1].readings[0].contains("Jones & Bartlett")) // double-escaped &amp; decoded

        // Bibliography headings + double-escaped &amp; + links
        val bib = parsed.blocks[6]
        assertEquals(3, bib.bibliographyItems.size)
        assertTrue(bib.bibliographyItems[0].isHeading)
        assertEquals("קריאת חובה", bib.bibliographyItems[0].text)
        assertFalse(bib.bibliographyItems[1].isHeading)
        assertTrue(bib.bibliographyItems[1].text.contains("John Wiley & Sons."))
        assertEquals(
            listOf("http://www.itu.org.il/Index.asp?ArticleID=13254&CategoryID=1512&Page=1"),
            bib.bibliographyItems[2].links,
        )
    }

    @Test
    fun parseSyllabusPageHtml_prefersRenderedUrlStateAndHtmlDirOverCoursePrimaryHiddenLangMarker() {
        // Reproduces live ID=899 state=2: Hebrew-taught course viewed in English has
        // <html dir="ltr" lang="en"> & ?state=2 while .course-detail.hidden still says "he"!
        val englishViewOfHebrewCourse = englishSyllabusSampleHtml()
            .replace("""<span class="course-detail-item">en</span>""", """<span class="course-detail-item">he</span>""")
        val parsedEn = MoodleSyllabusParsers.parseSyllabusPageHtml(
            html = englishViewOfHebrewCourse,
            pageUrl = "$baseUrl/local/syllabus_creator/syllabus_view.php?id=899&preview=1&state=2",
            baseUrl = baseUrl,
        )
        assertEquals(SyllabusLanguageState.ENGLISH, parsedEn.languageState)
        assertFalse("English view (state=2) must render LTR even when course hidden marker is 'he'", parsedEn.isRtl)

        // Reverse case: English-taught course viewed in Hebrew (<html dir="rtl" lang="he"> & ?state=1)
        val hebrewViewOfEnglishCourse = hebrewSyllabusSampleHtml()
            .replace("""<span class="course-detail-item">he</span>""", """<span class="course-detail-item">en</span>""")
        val parsedHe = MoodleSyllabusParsers.parseSyllabusPageHtml(
            html = hebrewViewOfEnglishCourse,
            pageUrl = "$baseUrl/local/syllabus_creator/syllabus_view.php?id=1354&preview=1&state=1",
            baseUrl = baseUrl,
        )
        assertEquals(SyllabusLanguageState.HEBREW, parsedHe.languageState)
        assertTrue("Hebrew view (state=1) must render RTL even when course hidden marker is 'en'", parsedHe.isRtl)
    }

    @Test
    fun parseSyllabusPageHtml_handlesIndependentPinAndDynamicDataOrderCollisions() {
        // Reproduces ID 904 where pin_blocks has data-order=1,2 and dynamic_blocks ALSO starts at data-order=1,2
        val html = """
            <html dir="rtl" lang="he"><body>
              <div class="syllabus_body">
                <input type="hidden" id="syllabus_id" value="904"/>
                <input type="hidden" id="syllabus_name_he" value="סמינר מתקדם"/>
                <div class="main_blocks">
                  <div class="pin_blocks">
                    <div class="block-container" data-order="2" data-type="course_info">
                      <div class="title"><div class="text">פרטי הקורס</div></div>
                      <div class="course-details">
                        <div class="course-detail credits"><span class="course-detail-desc">נק"ז</span><span class="course-detail-item">2</span></div>
                      </div>
                    </div>
                    <div class="block-container" data-order="1" data-type="course_staff">
                      <div class="title"><div class="text">צוות הקורס</div></div>
                      <div class="course-staff">
                        <div class="group-container" group="1" main_group="1">
                          <div class="lecturer-warpper">
                            <div class="lecturer-info-data">
                              <div class="lecturer-name"><div class="col-text">פרופ' כהן</div></div>
                              <div class="type"><div class="col-text">סמינר</div></div>
                            </div>
                          </div>
                        </div>
                      </div>
                    </div>
                  </div>
                  <div id="dynamic_blocks">
                    <div class="block-container" data-order="1" data-type="description">
                      <div class="title"><div class="text">תיאור הקורס</div></div>
                      <div class="plain-text-t">סמינר מחקרי.</div>
                    </div>
                    <div class="block-container" data-order="2" data-type="manner_sessment">
                      <div class="title"><div class="text">אופן הערכה</div></div>
                      <div class="td_manner">
                        <div class="grade_component_name">הרצאה</div>
                        <div class="ms_weight">100%</div>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val parsed = MoodleSyllabusParsers.parseSyllabusPageHtml(
            html,
            "$baseUrl/local/syllabus_creator/syllabus_view.php?id=904&preview=1",
            baseUrl,
        )
        assertEquals(
            listOf("course_info", "course_staff", "description", "manner_sessment"),
            parsed.blocks.map { it.type },
        )
    }

    @Test
    fun parseSyllabusPageHtml_detectsSingleLanguageUnavailablePlaceholder() {
        // Reproduces ID 903 where state=1 returns 0 blocks + explicit Hebrew notice while state=2 is in dropdown
        val html = """
            <html dir="rtl" lang="he"><body>
              <div class="syllabus_body">
                <input type="hidden" id="syllabus_id" value="903"/>
                <input type="hidden" id="syllabus_name_he" value="כותבים/ות אהבה"/>
                <input type="hidden" id="syllabus_name_en" value="Writing Love"/>
                <div class="fix_on_scroll">
                  <div class="dropdown-menu">
                    <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=903&amp;preview=1&amp;state=1">עברית</a>
                    <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=903&amp;preview=1&amp;state=2">אנגלית</a>
                  </div>
                </div>
                <div class="main_blocks">
                  <p>הסילבוס אינו זמין בעברית. ניתן לצפות בו באנגלית</p>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val parsed = MoodleSyllabusParsers.parseSyllabusPageHtml(
            html,
            "$baseUrl/local/syllabus_creator/syllabus_view.php?id=903&preview=1&state=1",
            baseUrl,
        )
        assertTrue(parsed.blocks.isEmpty())
        assertEquals(SyllabusLanguageState.HEBREW, parsed.languageState)
        assertNotNull(parsed.languageUnavailableMessage)
        assertTrue(parsed.languageUnavailableMessage!!.contains("אינו זמין בעברית"))
        assertEquals(2, parsed.availableLanguages.size)
    }

    @Test
    fun parseSyllabusPageHtml_parsesUnknownCustomBlockTypeGracefully() {
        val html = """
            <html dir="ltr" lang="en"><body>
              <div class="syllabus_body">
                <input type="hidden" id="syllabus_id" value="999"/>
                <div class="main_blocks">
                  <div id="dynamic_blocks">
                    <div class="block-container" data-order="1" data-type="lab_safety">
                      <div class="title"><div class="text">Lab Safety Rules</div></div>
                      <div class="custom-content">Always wear goggles.<br/>No food in lab.</div>
                    </div>
                  </div>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val parsed = MoodleSyllabusParsers.parseSyllabusPageHtml(
            html,
            "$baseUrl/local/syllabus_creator/syllabus_view.php?id=999&preview=1&state=2",
            baseUrl,
        )
        assertEquals(1, parsed.blocks.size)
        assertEquals("lab_safety", parsed.blocks[0].type)
        assertEquals("Lab Safety Rules", parsed.blocks[0].title)
        assertEquals("Always wear goggles.\nNo food in lab.", parsed.blocks[0].textBody)
    }

    @Test
    fun parseSyllabusPageHtml_stripsEscapedHtmlLinksInBibliographyAndExtractsUrls() {
        val html = """
            <html dir="rtl" lang="he"><body>
              <div class="syllabus_body">
                <input type="hidden" id="syllabus_id" value="1410"/>
                <input type="hidden" id="syllabus_name_he" value="מבוא לבינה מלאכותית"/>
                <div class="main_blocks">
                  <div id="dynamic_blocks">
                    <div class="block-container" data-order="1" data-type="description">
                      <div class="title"><div class="text">תיאור הקורס</div></div>
                      <div class="plain-text-t">Complexity bounds 0 &lt; p &lt; 1 and List&lt;String&gt;.&lt;br/&gt;Line two.</div>
                    </div>
                    <div class="block-container" data-order="2" data-type="bibliography">
                      <div class="title"><div class="text">ביבליוגרפיה</div></div>
                      <div class="bibliography-item" is_title="false">
                        <div class="bb_text">Russell, S. &amp;amp; Norvig, P. (2020). Artificial Intelligence. &lt;a href=&quot;https://aima.cs.berkeley.edu/&quot; target=&quot;_blank&quot;&gt;https://aima.cs.berkeley.edu/&lt;/a&gt;</div>
                      </div>
                      <div class="bibliography-item" is_title="false">
                        <div class="bb_text">Poole &amp;amp; Mackworth (2023). &amp;lt;a href=&amp;quot;https://artint.info/3e/html/ArtInt3e.html&amp;quot; target=&amp;quot;_blank&amp;quot;&amp;gt;Online edition&amp;lt;/a&amp;gt;</div>
                      </div>
                      <div class="bibliography-item" is_title="false">
                        <div class="bb_text">Truncated entry &lt;a href=&quot;https://example.org/ai-book&quot; target=&quot;_blank&quot;</div>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val parsed = MoodleSyllabusParsers.parseSyllabusPageHtml(
            html = html,
            pageUrl = "$baseUrl/local/syllabus_creator/syllabus_view.php?id=1410&preview=1&state=1",
            baseUrl = baseUrl,
        )

        val desc = parsed.blocks[0]
        assertEquals("Complexity bounds 0 < p < 1 and List<String>.\nLine two.", desc.textBody)

        val bib = parsed.blocks[1].bibliographyItems
        assertEquals(3, bib.size)

        // Single-escaped <a href> with redundant URL text stripped from body and exposed as clickable link
        assertEquals("Russell, S. & Norvig, P. (2020). Artificial Intelligence.", bib[0].text)
        assertFalse(bib[0].text.contains("<a"))
        assertEquals(listOf("https://aima.cs.berkeley.edu/"), bib[0].links)

        // Double-escaped &amp;lt;a href&amp;gt; keeps descriptive anchor label and extracts clickable link
        assertEquals("Poole & Mackworth (2023). Online edition", bib[1].text)
        assertFalse(bib[1].text.contains("<a"))
        assertEquals(listOf("https://artint.info/3e/html/ArtInt3e.html"), bib[1].links)

        // Truncated/unclosed <a href tag stripped cleanly and URL preserved
        assertEquals("Truncated entry", bib[2].text)
        assertEquals(listOf("https://example.org/ai-book"), bib[2].links)
    }

    @Test
    fun sanitizeCachedPayload_cleansLegacyCachedBibliographyRawHtml() {
        val legacy = ParsedCourseSyllabus(
            syllabusId = 1410L,
            pageUrl = "$baseUrl/local/syllabus_creator/syllabus_view.php?id=1410&preview=1&state=1",
            languageState = SyllabusLanguageState.HEBREW,
            isRtl = true,
            title = "מבוא לבינה מלאכותית",
            blocks = listOf(
                SyllabusSectionBlock(
                    type = "bibliography",
                    order = 1,
                    title = "ביבליוגרפיה",
                    bibliographyItems = listOf(
                        SyllabusBibliographyItem(
                            text = "Russell & Norvig <a href=\"https://aima.cs.berkeley.edu/\" target=\"_blank\">https://aima.cs.berkeley.edu/</a>",
                            links = emptyList(),
                        ),
                    ),
                ),
            ),
        )

        val sanitized = MoodleSyllabusParsers.sanitizeCachedPayload(legacy)
        val item = sanitized.blocks.single().bibliographyItems.single()
        assertEquals("Russell & Norvig", item.text)
        assertEquals(listOf("https://aima.cs.berkeley.edu/"), item.links)
    }

    // -------------------------------------------------------------------------
    // Strict parse error enforcement & AppErrorMapper mapping
    // -------------------------------------------------------------------------

    @Test
    fun parseSyllabusPageHtml_throwsOnMissingSyllabusBody() {
        assertThrowsParseException("missing_syllabus_body") {
            MoodleSyllabusParsers.parseSyllabusPageHtml(
                "<html><body><div id='region-main'>Unexpected HTML</div></body></html>",
                "$baseUrl/local/syllabus_creator/syllabus_view.php?id=1354&preview=1",
                baseUrl,
            )
        }
    }

    @Test
    fun parseSyllabusPageHtml_throwsOnMissingMainBlocks() {
        assertThrowsParseException("missing_main_blocks") {
            MoodleSyllabusParsers.parseSyllabusPageHtml(
                "<html><body><div class='syllabus_body'><input type='hidden' id='syllabus_id' value='1354'/></div></body></html>",
                "$baseUrl/local/syllabus_creator/syllabus_view.php?id=1354&preview=1",
                baseUrl,
            )
        }
    }

    @Test
    fun parseSyllabusPageHtml_throwsWhenBlocksAreEmptyWithoutLanguageUnavailableNotice() {
        assertThrowsParseException("empty_syllabus_blocks") {
            MoodleSyllabusParsers.parseSyllabusPageHtml(
                "<html><body><div class='syllabus_body'><input type='hidden' id='syllabus_id' value='1354'/><div class='main_blocks'></div></div></body></html>",
                "$baseUrl/local/syllabus_creator/syllabus_view.php?id=1354&preview=1",
                baseUrl,
            )
        }
    }

    @Test
    fun parseSyllabusPageHtml_throwsWhenAllBlocksContainNoReadableContent() {
        val html = """
            <html><body>
              <div class="syllabus_body">
                <input type="hidden" id="syllabus_id" value="1354"/>
                <div class="main_blocks">
                  <div class="block-container" data-order="1" data-type="description">
                    <div class="title"><div class="text">Course Description</div></div>
                    <div class="plain-text-t">   </div>
                  </div>
                </div>
              </div>
            </body></html>
        """.trimIndent()
        assertThrowsParseException("unparseable_syllabus_blocks") {
            MoodleSyllabusParsers.parseSyllabusPageHtml(
                html,
                "$baseUrl/local/syllabus_creator/syllabus_view.php?id=1354&preview=1",
                baseUrl,
            )
        }
    }

    @Test
    fun appErrorMapper_mapsSyllabusParseExceptionToFriendlyRetryableError() {
        val mapped = AppErrorMapper.from(
            throwable = SyllabusParseException("Missing syllabus body container", "missing_syllabus_body"),
            fallback = "Fallback error",
        )
        assertEquals(AppErrorKind.SERVER_ERROR, mapped.kind)
        assertTrue(mapped.isRetryable)
        assertTrue(mapped.message.contains("syllabus", ignoreCase = true))
        assertFalse(mapped.message.contains("missing_syllabus_body"))
    }

    // -------------------------------------------------------------------------
    // Helpers & realistic HTML fixtures
    // -------------------------------------------------------------------------

    private fun assertThrowsParseException(expectedReasonCode: String, block: () -> Unit) {
        try {
            block()
            fail("Expected SyllabusParseException($expectedReasonCode)")
        } catch (err: SyllabusParseException) {
            assertEquals(expectedReasonCode, err.reasonCode)
        }
    }

    private fun englishSyllabusSampleHtml(): String = """
        <html dir="ltr" lang="en"><body>
        <div class="syllabus_body preview">
          <input type="hidden" id="syllabus_id" value="1354"/>
          <input type="hidden" id="syllabus_name_he" value="מבוא לתקשורת נתונים"/>
          <input type="hidden" id="syllabus_name_en" value="Introduction to Data Communications"/>
          <input type="hidden" id="year" value="2027"/>
          <div class="fix_on_scroll">
            <div class="course-name">Introduction to Data Communications</div>
            <div class="dropdown-menu">
              <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=1354&amp;preview=1&amp;state=1">Hebrew</a>
              <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=1354&amp;preview=1&amp;state=2">English</a>
            </div>
          </div>
          <div class="main_blocks">
            <div class="pin_blocks">
              <div class="block-container" data-order="2" data-type="course_info">
                <div class="title"><div class="text">Course Details</div></div>
                <div class="course-details">
                  <div class="course-detail course_number"><span class="course-detail-desc">Course number</span><span class="course-detail-item">0-237.1.3041</span></div>
                  <div class="course-detail academic_year"><span class="course-detail-desc">Academic year</span><span class="course-detail-item">2027</span></div>
                  <div class="course-detail semester"><span class="course-detail-desc">Semester</span><span class="course-detail-item">Fall</span></div>
                  <div class="course-detail degree_level"><span class="course-detail-desc">Degree level</span><span class="course-detail-item">B.A/B.Sc</span></div>
                  <div class="course-detail department"><span class="course-detail-desc">Department</span><span class="course-detail-item">Information System Engineering</span></div>
                  <div class="course-detail course_structure">
                    <span class="course-detail-desc">Course structure</span>
                    <ul class="course-detail-item">
                      <li>Lecture - 3 Hours, 3.00 Credits</li>
                      <li>Exercise - 1 Hours, 0.50 Credits</li>
                    </ul>
                  </div>
                  <div class="course-detail passing_grade"><span class="course-detail-desc">Passing grade</span><span class="course-detail-item">56</span></div>
                  <div class="course-detail practice_hours"><span class="course-detail-desc">Hours</span><span class="course-detail-item">4</span></div>
                  <div class="course-detail credits"><span class="course-detail-desc">Credits</span><span class="course-detail-item">3.5</span></div>
                  <div class="course-detail ects"><span class="course-detail-desc">ECTS</span><span class="course-detail-item">5.25</span></div>
                  <div class="course-detail hidden"><span class="course-detail-desc">hidden</span><span class="course-detail-item">en</span></div>
                </div>
              </div>
              <div class="block-container" data-order="1" data-type="course_staff">
                <div class="title">
                  <div class="text">Course Staff</div>
                  <select class="filter_select">
                    <option value="all_groups">All groups</option>
                    <option value="1">Group 1</option>
                    <option value="2">Group 2</option>
                  </select>
                </div>
                <div class="titles"><div class="reception_hours"><div class="col-text">Office hours</div></div></div>
                <div class="course-staff">
                  <div class="group-container" group="1" main_group="1">
                    <div class="lecturer-warpper">
                      <div class="more-data">
                        <div class="reception_hours"><div class="col-text"></div></div>
                        <div class="learning_mode"><div class="col-text"><div>Hybrid</div><div>18.10.2026-15.01.2027</div></div></div>
                        <div class="learning_place"><div class="col-text"><div>[26] Kreitman Building</div><div>room 6</div></div></div>
                        <div class="learning_time"><div class="col-text"><div>Sunday</div><div>13:00-16:00</div></div></div>
                      </div>
                      <div class="lecturer-info-data">
                        <div class="lecturer-name"><div class="col-text">Prof. Y. OREN</div></div>
                        <div class="lecturer-email"><div class="col-text">yos@bgu.ac.il</div></div>
                        <div class="type"><div class="col-text">Lecture</div></div>
                      </div>
                    </div>
                  </div>
                  <div class="group-container" group="2" main_group="2">
                    <div class="lecturer-warpper">
                      <div class="more-data">
                        <div class="reception_hours"><div class="col-text"></div></div>
                        <div class="learning_mode"><div class="col-text"><div>Classroom</div><div>18.10.2026-15.01.2027</div></div></div>
                        <div class="learning_place"><div class="col-text"><div>[35] Deichmann</div><div>room 311</div></div></div>
                        <div class="learning_time"><div class="col-text"><div>Wednesday</div><div>09:00-12:00</div></div></div>
                      </div>
                      <div class="lecturer-info-data">
                        <div class="lecturer-name"><div class="col-text">MR. N. DOLEV</div></div>
                        <div class="lecturer-email"><div class="col-text">nivdol@post.bgu.ac.il</div></div>
                        <div class="type"><div class="col-text">Exercise</div></div>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
            <div id="dynamic_blocks">
              <div class="block-container" data-order="3" data-type="description">
                <div class="title"><div class="text">Course Description</div></div>
                <div class="plain-text-t">Objective: To impart basic knowledge in data communications.</div>
              </div>
              <div class="block-container" data-order="4" data-type="learn_outcome">
                <div class="title"><div class="text">Learning Outcomes</div></div>
                <div class="item_row_p"><div class="num_order">1.</div><div class="text-p">Understand packet switching.</div></div>
              </div>
              <div class="block-container" data-order="5" data-type="manner_sessment">
                <div class="title"><div class="text">Evaluation Methods</div></div>
                <input id="total_weight" type="hidden" value="100"/>
                <div class="td_manner"><div class="grade_component_name">Written exam</div><div class="ms_weight">60%</div><div class="ms_comments"></div><div class="grade_component_term">At the end of the semester</div></div>
                <div class="td_manner"><div class="grade_component_name">Quiz</div><div class="ms_weight">15%</div><div class="ms_comments">Midterm</div><div class="grade_component_term">During the semester</div></div>
                <div class="td_manner"><div class="grade_component_name">Homework</div><div class="ms_weight">20%</div><div class="ms_comments"></div><div class="grade_component_term">During the semester</div></div>
                <div class="td_manner"><div class="grade_component_name">Attendance</div><div class="ms_weight">5%</div><div class="ms_comments">Participation Bonus</div><div class="grade_component_term">During the semester</div></div>
              </div>
              <div class="block-container" data-order="6" data-type="requirements">
                <div class="title"><div class="text">Course Requirements</div></div>
                <div class="item_row_p"><div class="num_order">1.</div><div class="text-p">Prerequisites: Probability and Operating Systems</div></div>
              </div>
              <div class="block-container" data-order="7" data-type="study_subject">
                <div class="title"><div class="text">Course Outline and Schedule</div></div>
                <div class="border_title">
                  <div class="col_date hidden"><div class="col_text">Date</div></div>
                  <div class="col_subject"><div class="col_text">Subject</div></div>
                  <div class="col_model hidden"><div class="col_text">Lesson Format</div></div>
                  <div class="col_bib hidden"><div class="col_text">Bibliography</div></div>
                  <div class="col_other hidden"><div class="col_text">Custom Column</div></div>
                </div>
                <div class="border_rows">
                  <div class="p-study-row">
                    <div class="num_row">1.</div>
                    <div class="date-t hidden"></div>
                    <div class="sub-t">Introduction: Internet structure and ISPs</div>
                    <div class="model-t hidden">On-Campus</div>
                    <div class="other-t hidden"></div>
                  </div>
                  <div class="p-study-row">
                    <div class="num_row">2.</div>
                    <div class="date-t hidden"></div>
                    <div class="sub-t">Application layer: Web and HTTP</div>
                    <div class="model-t hidden">On-Campus</div>
                    <div class="other-t hidden"></div>
                  </div>
                </div>
              </div>
              <div class="block-container" data-order="8" data-type="bibliography">
                <div class="title"><div class="text">Bibliography</div></div>
                <div class="bibliography-item" is_title="false"><div class="bb_text">Kurose J. (2005). Computer networking.</div></div>
              </div>
            </div>
          </div>
        </div>
        </body></html>
    """.trimIndent()

    private fun hebrewSyllabusSampleHtml(): String = """
        <html dir="rtl" lang="he"><body>
        <div class="syllabus_body preview">
          <input type="hidden" id="syllabus_id" value="899"/>
          <input type="hidden" id="syllabus_name_he" value="הנדסת איכות תוכנה"/>
          <input type="hidden" id="syllabus_name_en" value="Software Quality Engineering"/>
          <input type="hidden" id="year" value="2027"/>
          <div class="fix_on_scroll">
            <div class="course-name">הנדסת איכות תוכנה</div>
            <div class="dropdown-menu">
              <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=899&amp;preview=1&amp;state=1">עברית</a>
              <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=899&amp;preview=1&amp;state=2">אנגלית</a>
            </div>
          </div>
          <div class="main_blocks">
            <div class="pin_blocks">
              <div class="block-container" data-order="2" data-type="course_info">
                <div class="title"><div class="text">פרטי הקורס</div></div>
                <div class="course-details">
                  <div class="course-detail course_number"><span class="course-detail-desc">מספר הקורס</span><span class="course-detail-item">0-237.1.3501</span></div>
                  <div class="course-detail academic_year"><span class="course-detail-desc">שנה אקדמית</span><span class="course-detail-item">תשפ"ז</span></div>
                  <div class="course-detail foreign_year"><span class="course-detail-desc">שנה לועזית</span><span class="course-detail-item">2027</span></div>
                  <div class="course-detail semester"><span class="course-detail-desc">סמסטר</span><span class="course-detail-item">א</span></div>
                  <div class="course-detail credits"><span class="course-detail-desc">נקודות זכות</span><span class="course-detail-item">3.5</span></div>
                  <div class="course-detail hidden"><span class="course-detail-desc">מוסתר</span><span class="course-detail-item">he</span></div>
                </div>
              </div>
              <div class="block-container" data-order="1" data-type="course_staff">
                <div class="title">
                  <div class="text">צוות הקורס</div>
                  <select class="filter_select"><option value="all_groups">הכל</option><option value="1">קבוצה 1</option></select>
                </div>
                <div class="course-staff">
                  <div class="group-container" group="1" main_group="1">
                    <div class="lecturer-warpper">
                      <div class="more-data">
                        <div class="reception_hours"><div class="col-text">בזום בקביעה מראש</div></div>
                        <div class="learning_mode"><div class="col-text"><div>כיתה</div></div></div>
                        <div class="learning_place"><div class="col-text"><div>[26] קרייטמן</div><div>חדר 4</div></div></div>
                        <div class="learning_time"><div class="col-text"><div>יום שלישי</div><div>09:00-12:00</div></div></div>
                      </div>
                      <div class="lecturer-info-data">
                        <div class="lecturer-name"><div class="col-text">ד"ר א. אליסף</div></div>
                        <div class="lecturer-email"><div class="col-text">achiya@bgu.ac.il</div></div>
                        <div class="type"><div class="col-text">שעור</div></div>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
            <div id="dynamic_blocks">
              <div class="block-container" data-order="3" data-type="description">
                <div class="title"><div class="text">תיאור הקורס</div></div>
                <div class="plain-text-t">קורס זה סוקר את עקרונות הנדסת איכות תוכנה.</div>
              </div>
              <div class="block-container" data-order="5" data-type="free_text">
                <div class="title"><div class="text">קורסי קדם</div></div>
                <div class="editfree_text_wrapper">
                  <div class="plain-text-t">הנדסת תוכנה:<br/>- 202-12031: תכנות מערכות</div>
                </div>
              </div>
              <div class="block-container" data-order="6" data-type="manner_sessment">
                <div class="title"><div class="text">אופן הערכה</div></div>
                <input id="total_weight" type="hidden" value="100"/>
                <div class="td_manner"><div class="grade_component_name">תרגילי בית</div><div class="ms_weight">30%</div><div class="ms_comments">חובת מעבר</div><div class="grade_component_term">במהלך הסמסטר</div></div>
                <div class="td_manner"><div class="grade_component_name">בחינה בכתב</div><div class="ms_weight">70%</div><div class="ms_comments">חובת מעבר</div><div class="grade_component_term">סוף הסמסטר</div></div>
                <div class="td_manner"><div class="grade_component_name">בונוס</div><div class="ms_weight">ללא</div><div class="ms_comments">עד 5 נקודות בונוס</div><div class="grade_component_term"></div></div>
              </div>
              <div class="block-container" data-order="8" data-type="study_subject">
                <div class="title"><div class="text">נושאי הקורס בחלוקה לשבועות</div></div>
                <div class="border_title">
                  <div class="col_date"><div class="col_text">תאריך</div></div>
                  <div class="col_subject"><div class="col_text">נושא</div></div>
                  <div class="col_model hidden"><div class="col_text">מודל השיעור</div></div>
                  <div class="col_bib"><div class="col_text">מקורות לשיעור</div></div>
                  <div class="col_other"><div class="col_text">תרגול</div></div>
                </div>
                <div class="border_rows">
                  <div class="p-study-row">
                    <div class="num_row">1.</div>
                    <div class="date-t"></div>
                    <div class="sub-t">SQA research</div>
                    <div class="model-t hidden">קמפוס</div>
                    <div class="bib"></div>
                    <div class="other-t">--------</div>
                  </div>
                  <div class="p-study-row">
                    <div class="num_row">2.</div>
                    <div class="date-t">21.10.2026</div>
                    <div class="sub-t">Unit testing</div>
                    <div class="model-t hidden">קמפוס</div>
                    <div class="bib">
                      <div class="bib-t">O'Connor (2015). Jones &amp;amp; Bartlett</div>
                      <div class="bib-t">Beck (2003). TDD</div>
                    </div>
                    <div class="other-t">UT – intro</div>
                  </div>
                </div>
              </div>
              <div class="block-container" data-order="9" data-type="bibliography">
                <div class="title"><div class="text">ביבליוגרפיה</div></div>
                <div class="bibliography-item bb_item_print_title" is_title="true">קריאת חובה</div>
                <div class="bibliography-item" is_title="false"><div class="bb_text">Naik K. (2008). John Wiley &amp;amp; Sons.</div></div>
                <div class="bibliography-item" is_title="false">
                  <div class="bb_text">Article <a href="http://www.itu.org.il/Index.asp?ArticleID=13254&amp;CategoryID=1512&amp;Page=1">link</a></div>
                </div>
              </div>
            </div>
          </div>
        </div>
        </body></html>
    """.trimIndent()
}
