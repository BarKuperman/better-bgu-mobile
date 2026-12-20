package com.betterbgu.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodleHtmlTableParserTest {

    private val baseUrl = "https://moodle.bgu.ac.il/moodle/course/view.php?id=68311"

    private fun cellText(cell: HtmlTableCell): String =
        cell.spans.joinToString("") { MoodleHtmlTableParser.spanText(it) }

    @Test
    fun `parses real BGU Assignment Schedule label table with RTL order and cell alignments`() {
        val html = """
            <div class="no-overflow"><div class="no-overflow"><h3 dir="ltr" style="text-align: left;">Assignment Schedule</h3>
            <table style="color: #495057; font-size: 0.9375rem; font-family: Arial, Helvetica, sans-serif; width: 94.8211%; height: 267.125px; margin-left: 0px; margin-right: auto;">
            <thead>
            <tr style="height: 47.6562px;">
            <th dir="ltr" style="width: 37.4382%; text-align: center;" scope="col">Weight</th>
            <th dir="ltr" style="width: 26.0872%; text-align: center;" scope="col">Due Date</th>
            <th dir="ltr" style="width: 25.1911%; text-align: center;" scope="col">Release Date </th>
            <th dir="ltr" style="width: 11.2514%; text-align: left;" scope="col">Assignment</th>
            </tr>
            </thead>
            <tbody>
            <tr style="height: 25.5px;">
            <td style="width: 37.4382%; text-align: center;">5%</td>
            <td style="text-align: center; width: 26.0872%;">12/11</td>
            <td style="text-align: center; width: 25.1911%;">29/10</td>
            <td dir="ltr" style="width: 11.2514%; text-align: left;">Unit Testing </td>
            </tr>
            <tr style="height: 25.5px;">
            <td style="width: 37.4382%; text-align: center;">0%</td>
            <td style="text-align: center; width: 26.0872%;">---</td>
            <td style="text-align: center; width: 25.1911%;">12/11</td>
            <td dir="ltr" style="width: 11.2514%; text-align: left;">CFG</td>
            </tr>
            <tr style="height: 47.6562px;">
            <td style="width: 37.4382%; text-align: center;">0%</td>
            <td style="text-align: center; width: 26.0872%;">---</td>
            <td style="text-align: center; width: 25.1911%;">19/11</td>
            <td dir="ltr" style="width: 11.2514%; text-align: left;">Symbolic Execution </td>
            </tr>
            <tr style="height: 47.6562px;">
            <td style="width: 37.4382%; text-align: center;">0%</td>
            <td style="text-align: center; width: 26.0872%;">---</td>
            <td style="text-align: center; width: 25.1911%;">26/11</td>
            <td dir="ltr" style="width: 11.2514%; text-align: left;">Domain Testing</td>
            </tr>
            <tr style="height: 47.6562px;">
            <td style="width: 37.4382%; text-align: center;">10%</td>
            <td style="text-align: center; width: 26.0872%;">27/12</td>
            <td style="text-align: center; width: 25.1911%;">7/12</td>
            <td dir="ltr" style="width: 11.2514%; text-align: left;">System Testing</td>
            </tr>
            <tr style="height: 25.5px;">
            <td style="width: 37.4382%; text-align: center;">15%</td>
            <td style="text-align: center; width: 26.0872%;">10/1</td>
            <td style="text-align: center; width: 25.1911%;">24/12</td>
            <td dir="ltr" style="width: 11.2514%; text-align: left;">CST</td>
            </tr>
            </tbody>
            </table></div></div>
        """.trimIndent()

        val blocks = MoodleAnnouncementParsers.parseHtmlBlocks(html, baseUrl)
        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is HtmlBlock.Heading)
        val table = blocks[1] as HtmlBlock.Table

        assertTrue(table.hasHeaderRow)
        assertTrue("BGU RTL-editor English table should render RTL so Assignment sits on the left", table.isRtl)
        assertEquals(7, table.structuredRows.size)
        assertEquals(7, table.rows.size)

        val header = table.structuredRows[0]
        assertEquals(listOf("Weight", "Due Date", "Release Date", "Assignment"), header.map(::cellText))
        assertEquals(
            listOf(
                HtmlCellAlignment.CENTER,
                HtmlCellAlignment.CENTER,
                HtmlCellAlignment.CENTER,
                HtmlCellAlignment.LEFT,
            ),
            header.map { it.alignment },
        )

        val firstBody = table.structuredRows[1]
        assertEquals(listOf("5%", "12/11", "29/10", "Unit Testing"), firstBody.map(::cellText))
        assertEquals(HtmlCellAlignment.LEFT, firstBody[3].alignment)
    }

    @Test
    fun `preserves newlines between block children inside table cells and trims nbsp`() {
        val html = """
            <table>
              <tr><th>Topic</th><th>Notes</th></tr>
              <tr>
                <td><p>Lecture 1</p><p>Intro &amp; Setup</p></td>
                <td><div>Line A</div><ul><li>Item 1</li><li>Item 2</li></ul></td>
              </tr>
              <tr>
                <td>&nbsp;</td>
                <td>Only note</td>
              </tr>
            </table>
        """.trimIndent()

        val table = MoodleAnnouncementParsers.parseHtmlBlocks(html, baseUrl).single() as HtmlBlock.Table
        assertEquals(3, table.structuredRows.size)
        assertEquals("Lecture 1\nIntro & Setup", cellText(table.structuredRows[1][0]))
        assertEquals("Line A\n• Item 1\n• Item 2", cellText(table.structuredRows[1][1]))
        assertTrue(table.structuredRows[2][0].spans.isEmpty())
        assertEquals("Only note", cellText(table.structuredRows[2][1]))
    }

    @Test
    fun `normalizes colspan and rowspan without shifting columns`() {
        val html = """
            <table>
              <tr><th colspan="3">Course Grading</th></tr>
              <tr><td rowspan="2">Exams</td><td>Midterm</td><td>20%</td></tr>
              <tr><td>Final</td><td>60%</td></tr>
              <tr><td>Homework</td><td colspan="2">20% total</td></tr>
            </table>
        """.trimIndent()

        val table = MoodleAnnouncementParsers.parseHtmlBlocks(html, baseUrl).single() as HtmlBlock.Table
        assertEquals(4, table.structuredRows.size)

        // Banner row spans all 3 columns
        assertEquals(1, table.structuredRows[0].size)
        assertEquals(3, table.structuredRows[0][0].colSpan)
        assertEquals(3, table.rows[0].size)

        // Row 2 gets an empty continuation cell in column 0 so Final stays in column 1 and 60% in column 2
        assertEquals(listOf("Exams", "Midterm", "20%"), table.structuredRows[1].map(::cellText))
        assertEquals(listOf("", "Final", "60%"), table.structuredRows[2].map(::cellText))

        // Row 3 has Homework in col 0 and merged 2-col cell in cols 1..2
        assertEquals(2, table.structuredRows[3].size)
        assertEquals(1, table.structuredRows[3][0].colSpan)
        assertEquals(2, table.structuredRows[3][1].colSpan)
        assertEquals("20% total", cellText(table.structuredRows[3][1]))
    }

    @Test
    fun `does not pull rows from nested tables into outer table`() {
        val html = """
            <table>
              <tr><th>Section</th><th>Details</th></tr>
              <tr>
                <td>Week 1</td>
                <td>
                  <table>
                    <tr><td>Inner A</td><td>Inner B</td></tr>
                  </table>
                </td>
              </tr>
            </table>
        """.trimIndent()

        val table = MoodleAnnouncementParsers.parseHtmlBlocks(html, baseUrl).single() as HtmlBlock.Table
        assertEquals(2, table.structuredRows.size)
        assertEquals("Week 1", cellText(table.structuredRows[1][0]))
        assertEquals("Inner A | Inner B", cellText(table.structuredRows[1][1]))
    }

    @Test
    fun `detects Hebrew RTL tables and honors explicit dir ltr override`() {
        val hebrewHtml = """
            <table>
              <tr><th>שבוע</th><th>נושא ההרצאה</th></tr>
              <tr><td>1</td><td>מבוא למערכות</td></tr>
            </table>
        """.trimIndent()
        val hebrewTable = MoodleAnnouncementParsers.parseHtmlBlocks(hebrewHtml, baseUrl).single() as HtmlBlock.Table
        assertTrue(hebrewTable.isRtl)

        val explicitLtrHtml = """
            <table dir="ltr">
              <tr><th dir="ltr">Col A</th><th dir="ltr">Col B</th></tr>
              <tr><td>1</td><td>2</td></tr>
            </table>
        """.trimIndent()
        val explicitLtrTable = MoodleAnnouncementParsers.parseHtmlBlocks(explicitLtrHtml, baseUrl).single() as HtmlBlock.Table
        assertFalse(explicitLtrTable.isRtl)

        val plainEnglishHtml = """
            <table>
              <tr><th>Assignment</th><th>Due</th></tr>
              <tr><td>HW1</td><td>10/11</td></tr>
            </table>
        """.trimIndent()
        val plainEnglishTable = MoodleAnnouncementParsers.parseHtmlBlocks(plainEnglishHtml, baseUrl).single() as HtmlBlock.Table
        assertFalse(plainEnglishTable.isRtl)
    }

    @Test
    fun `infers bold first row as header and trims empty outer spacer columns`() {
        val html = """
            <table>
              <tr><td>&nbsp;</td><td><strong>Component</strong></td><td><strong>Percent</strong></td><td></td></tr>
              <tr><td></td><td>Labs</td><td>30%</td><td>&nbsp;</td></tr>
              <tr><td></td><td>Exam</td><td>70%</td><td></td></tr>
            </table>
        """.trimIndent()

        val table = MoodleAnnouncementParsers.parseHtmlBlocks(html, baseUrl).single() as HtmlBlock.Table
        assertTrue(table.hasHeaderRow)
        assertEquals(3, table.structuredRows.size)
        assertEquals(listOf("Component", "Percent"), table.structuredRows[0].map(::cellText))
        assertTrue(table.structuredRows[0].all { it.isHeader })
        assertEquals(listOf("Labs", "30%"), table.structuredRows[1].map(::cellText))
    }
}
