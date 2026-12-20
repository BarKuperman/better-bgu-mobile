package com.betterbgu.app.ui.theme

import com.betterbgu.app.core.network.HtmlBlock
import com.betterbgu.app.core.network.HtmlInlineSpan
import com.betterbgu.app.core.network.HtmlTableCell
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlTableLayoutRulesTest {

    private fun plainCell(text: String, isHeader: Boolean = false, colSpan: Int = 1): HtmlTableCell =
        HtmlTableCell(
            spans = if (text.isEmpty()) emptyList() else listOf(HtmlInlineSpan.Plain(text)),
            colSpan = colSpan,
            isHeader = isHeader,
        )

    @Test
    fun `sizes Assignment Schedule compactly with Weight smallest and Assignment widest`() {
        val html = """
            <table>
              <thead>
                <tr>
                  <th dir="ltr" style="width: 37.4382%; text-align: center;">Weight</th>
                  <th dir="ltr" style="width: 26.0872%; text-align: center;">Due Date</th>
                  <th dir="ltr" style="width: 25.1911%; text-align: center;">Release Date</th>
                  <th dir="ltr" style="width: 11.2514%; text-align: left;">Assignment</th>
                </tr>
              </thead>
              <tbody>
                <tr><td>5%</td><td>12/11</td><td>29/10</td><td dir="ltr">Unit Testing</td></tr>
                <tr><td>0%</td><td>---</td><td>19/11</td><td dir="ltr">Symbolic Execution</td></tr>
                <tr><td>15%</td><td>10/1</td><td>24/12</td><td dir="ltr">CST</td></tr>
              </tbody>
            </table>
        """.trimIndent()

        val table = MoodleAnnouncementParsers.parseHtmlBlocks(html).single() as HtmlBlock.Table
        val phoneLayout = HtmlTableLayoutRules.computeLayout(table, availableWidthDp = 340f)

        assertEquals(4, phoneLayout.columnWidthsDp.size)
        // Must never inflate short columns like "Weight" / "5%" to 240dp
        assertTrue("Weight column should stay compact, was ${phoneLayout.columnWidthsDp[0]}", phoneLayout.columnWidthsDp[0] <= 80f)
        // Assignment column should be wider than Weight column despite inverted TinyMCE inline %
        assertTrue(
            "Assignment (${phoneLayout.columnWidthsDp[3]}) should be wider than Weight (${phoneLayout.columnWidthsDp[0]})",
            phoneLayout.columnWidthsDp[3] > phoneLayout.columnWidthsDp[0],
        )
        // Fits gently into 340dp without breaking words or forcing horizontal scroll
        assertFalse(phoneLayout.needsHorizontalScroll)
        assertEquals(340f, phoneLayout.totalWidthDp, 0.5f)
    }

    @Test
    fun `expands narrow 2-column table proportionally to fill available width`() {
        val table = HtmlBlock.Table(
            rows = emptyList(),
            hasHeaderRow = true,
            structuredRows = listOf(
                listOf(plainCell("Part", isHeader = true), plainCell("Weight", isHeader = true)),
                listOf(plainCell("Homework"), plainCell("30%")),
                listOf(plainCell("Final Exam"), plainCell("70%")),
            ),
        )

        val layout = HtmlTableLayoutRules.computeLayout(table, availableWidthDp = 360f)
        assertFalse(layout.needsHorizontalScroll)
        assertEquals(360f, layout.totalWidthDp, 0.5f)
        assertTrue(layout.columnWidthsDp[0] > layout.columnWidthsDp[1])
    }

    @Test
    fun `enables true horizontal scrolling for wide 6-column syllabus tables`() {
        val table = HtmlBlock.Table(
            rows = emptyList(),
            hasHeaderRow = true,
            structuredRows = listOf(
                listOf(
                    plainCell("שבוע", isHeader = true),
                    plainCell("תאריך", isHeader = true),
                    plainCell("נושא ההרצאה", isHeader = true),
                    plainCell("תרגול", isHeader = true),
                    plainCell("מטלות להגשה", isHeader = true),
                    plainCell("הערות נוספות", isHeader = true),
                ),
                listOf(
                    plainCell("1"),
                    plainCell("25/10/2026"),
                    plainCell("מבוא לתכנות מערכות עתירות ביצועים"),
                    plainCell("תרגול 1 - זיכרון ומטמון"),
                    plainCell("מטלה 1 - אופטימיזציה"),
                    plainCell("חובה לקרוא פרק 1 לפני השיעור"),
                ),
            ),
            isRtl = true,
        )

        val layout = HtmlTableLayoutRules.computeLayout(table, availableWidthDp = 340f)
        assertTrue("Wide 6-column table must enable horizontal scroll", layout.needsHorizontalScroll)
        assertTrue(
            "Total width (${layout.totalWidthDp}) must exceed availableWidth (340f)",
            layout.totalWidthDp > 340f,
        )
        assertEquals(6, layout.columnWidthsDp.size)
        // Prose columns must remain capped at 200dp so text wraps cleanly
        assertTrue(layout.columnWidthsDp.all { it <= 200.5f })
        assertTrue(layout.columnWidthsDp[0] < layout.columnWidthsDp[2])
    }

    @Test
    fun `computes spanWidthDp accurately across merged columns`() {
        val widths = listOf(60f, 80f, 110f, 130f)
        assertEquals(60f, HtmlTableLayoutRules.spanWidthDp(widths, startCol = 0, colSpan = 1), 0.01f)
        assertEquals(190f, HtmlTableLayoutRules.spanWidthDp(widths, startCol = 1, colSpan = 2), 0.01f)
        assertEquals(380f, HtmlTableLayoutRules.spanWidthDp(widths, startCol = 0, colSpan = 4), 0.01f)
        // Clamps safely if colSpan exceeds column list
        assertEquals(240f, HtmlTableLayoutRules.spanWidthDp(widths, startCol = 2, colSpan = 5), 0.01f)
    }

    @Test
    fun `falls back gracefully when only legacy rows are populated`() {
        val legacyTable = HtmlBlock.Table(
            rows = listOf(
                listOf(listOf(HtmlInlineSpan.Plain("Name")), listOf(HtmlInlineSpan.Plain("Score"))),
                listOf(listOf(HtmlInlineSpan.Plain("Quiz 1")), listOf(HtmlInlineSpan.Plain("95"))),
            ),
            hasHeaderRow = true,
        )

        val layout = HtmlTableLayoutRules.computeLayout(legacyTable, availableWidthDp = 320f)
        assertEquals(2, layout.columnWidthsDp.size)
        assertEquals(320f, layout.totalWidthDp, 0.5f)
        assertFalse(layout.needsHorizontalScroll)
    }
}
