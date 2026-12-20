package com.betterbgu.app.core.network.gezer

import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GezerExamsParsersTest {

    @Test
    fun `decodeGezerHtml decodes windows-1255 Hebrew bytes without charset header and UTF-8 when valid`() {
        val hebrewSample = "סריקת מחברות בחינה - קובץ המחברת - המשך"
        val win1255Bytes = hebrewSample.toByteArray(GezerExamsParsers.WINDOWS_1255)
        val utf8Bytes = hebrewSample.toByteArray(Charsets.UTF_8)

        assertEquals(hebrewSample, GezerExamsParsers.decodeGezerHtml(win1255Bytes, contentTypeCharset = null))
        assertEquals(hebrewSample, GezerExamsParsers.decodeGezerHtml(utf8Bytes, contentTypeCharset = null))
        assertEquals(
            hebrewSample,
            GezerExamsParsers.decodeGezerHtml(win1255Bytes, contentTypeCharset = GezerExamsParsers.WINDOWS_1255),
        )
    }

    @Test
    fun `inspectAuthState distinguishes Authenticated, SessionExpired, and InvalidCredentials`() {
        val expiredHtml = """
            <form action="main.php" method=POST>
              <span class="redhebText" id="errorfound">נמצאו שגיאות במילוי השדות הבאים - פרטי השגיאה מופיעים ליד כל שדה:</span>
              <input type="text" id="username" name="username" value="">
              <input type="password" id="pass" name="pass" value="">
              <input type="text" id="id" name="id" value="">
              <span id="iderror">זה שדה חובה, ולא הוזן ערך</span>
            </form>
        """.trimIndent()
        assertEquals(GezerAuthPageState.SessionExpired, GezerExamsParsers.inspectAuthState(expiredHtml))

        val invalidHtml = """
            <form action="main.php" method=POST>
              <span class="redhebText" id="errorfound">כניסה שגויה - נא לנסות שנית</span>
              <input type="text" id="username" name="username" value="student1">
              <input type="password" id="pass" name="pass" value="">
              <input type="text" id="id" name="id" value="123456789">
            </form>
        """.trimIndent()
        val invalidState = GezerExamsParsers.inspectAuthState(invalidHtml)
        assertTrue(invalidState is GezerAuthPageState.InvalidCredentials)
        assertTrue((invalidState as GezerAuthPageState.InvalidCredentials).message.contains("כניסה שגויה"))

        val authedHtml = """
            <h1>סריקת מחברות בחינה - לוח בחינות עדכני</h1>
            <form name="form1" action="tiflink.php" method=POST><table></table></form>
        """.trimIndent()
        assertEquals(GezerAuthPageState.Authenticated, GezerExamsParsers.inspectAuthState(authedHtml))
    }

    @Test
    fun `parseExamListPage parses upcoming exams, graded decimal rows, variable column counts, and empty semesters`() {
        val html = """
            <!DOCTYPE html>
            <html lang="he"><body dir=rtl>
            <h3 class="myBHebh3">הסמסטר הנוכחי</h3>
            <form name="form1" action="tiflink.php" method=POST>
              <table>
                <caption><span class="hebLargerText">שנה"ל תשפ''ז סמסטר א'</span></caption>
                <tr>
                  <th scope="col">מס' קורס</th><th scope="col">שם קורס</th><th scope="col">קב'</th>
                  <th scope="col">תקופת בחינות</th><th scope="col">מועד</th><th scope="col">תאריך הבחינה</th>
                  <th scope="col">מחברת בחינה</th><th scope="col">שאלון/ציונים</th>
                  <th scope="col">עירעורים</th><th scope="col">בקשות</th><th scope="col">תאריך פירסום ציונים</th>
                </tr>
                <tr>
                  <th scope="row" dir=ltr><span class="hebText">23212081</span></th>
                  <td><span class="hebText">תכנות מערכות עתירות ביצועים</span></td>
                  <td><span class="hebText">1</span></td>
                  <td><span class="hebText">תום לימודים סמסטר א'</span></td>
                  <td><span class="hebText">א'</span></td>
                  <td dir=ltr><span class="hebText">05.02.2027</span></td>
                  <td><span class="hebText">הבחינה טרם התקיימה</span></td>
                  <td><span class="hebText">אין</span></td>
                  <td>&nbsp;</td>
                  <td>&nbsp;</td>
                </tr>
                <tr>
                  <th scope="row" dir=ltr><span class="hebText">23212081</span></th>
                  <td><span class="hebText">תכנות מערכות עתירות ביצועים</span></td>
                  <td><span class="hebText">1</span></td>
                  <td><span class="hebText">בחינה חריגה</span></td>
                  <td><span class="hebText">מיוחד</span></td>
                  <td dir=ltr><span class="hebText">טרם שובצה</span></td>
                  <td><span class="hebText">המחברת טרם נסרקה</span></td>
                  <td><span class="hebText">אין</span></td>
                  <td>&nbsp;</td>
                </tr>
                <tr>
                  <th scope="row" dir=ltr><span class="hebText">20212011</span></th>
                  <td><span class="hebText"> מודלים חישוביים </span></td>
                  <td><span class="hebText">2</span></td>
                  <td><span class="hebText">תום לימודים סמסטר ב'</span></td>
                  <td><span class="hebText">א'</span></td>
                  <td dir=ltr><span class="hebText">07.07.2026</span></td>
                  <td><input type=submit name="exTESTTOKEN1==" value="קובץ המחברת" class="buttonSmallEntry"></td>
                  <td>
                    <span class="hebText">ציון בחינה: 74.4</span>
                    <span class="hebText">ציון סופי: 75</span>
                  </td>
                  <td><input type=submit name="apTEST==" value="הגשת ערעור"></td>
                  <td>&nbsp;</td>
                  <td><span class="hebText">23/07/2026 11:56:11</span></td>
                </tr>
                <tr>
                  <th scope="row" dir=ltr><span class="hebText">20212011</span></th>
                  <td><span class="hebText">מודלים חישוביים</span></td>
                  <td><span class="hebText">2</span></td>
                  <td><span class="hebText">תום לימודים סמסטר ב'</span></td>
                  <td><span class="hebText">ב'</span></td>
                  <td dir=ltr><span class="hebText">09.08.2026</span></td>
                  <td><span class="hebText">חשיפת בחינה אצל המרצה ת. חשיפה ראשונה: 16.09.2026 14:00</span></td>
                  <td><span class="hebText">לא דווח לך ציון לבחינה. אם נבחנת בבחינה ,אנא פנה/י למחלקה</span></td>
                  <td>&nbsp;</td>
                  <td>&nbsp;</td>
                  <td><span class="hebText">23/08/2026 10:55:37</span></td>
                </tr>
                <tr>
                  <th scope="row" dir=ltr><span class="hebText">20212011</span></th>
                  <td><span class="hebText">מודלים חישוביים</span></td>
                  <td><span class="hebText">2</span></td>
                  <td><span class="hebText">בחינה חריגה</span></td>
                  <td><span class="hebText">בוחן 2</span></td>
                  <td dir=ltr><span class="hebText">12.06.2026</span></td>
                  <td><input type=submit name="exQUIZTOKEN==" value="קובץ המחברת"></td>
                  <td><span class="hebText">ציון בחינה: 55.7</span></td>
                  <td>&nbsp;</td>
                  <td>&nbsp;</td>
                  <td><span class="hebText">29/06/2026 13:05:55</span></td>
                </tr>
              </table>
              <input type=hidden name="isheb" value="1">
            </form>
            <h3 class="myBHebh3">הסמסטר הקודם</h3>
            <form name="form2" action="tiflink.php" method=POST>
              <span class="hebLargerText">שנה"ל תשפ''ו סמסטר קיץ  - לא נמצאו מבחנים</span>
              <input type=hidden name="isheb" value="1">
            </form>
            </body></html>
        """.trimIndent()

        val semesters = GezerExamsParsers.parseExamListPage(html, baseSemesterOrder = 0)
        assertEquals(2, semesters.size)

        val current = semesters[0]
        assertEquals("שנה\"ל תשפ''ז סמסטר א'", current.semesterTitle)
        assertEquals(5, current.rows.size)

        val upcoming = current.rows[0]
        assertEquals("23212081", upcoming.courseNumber)
        assertEquals("תכנות מערכות עתירות ביצועים", upcoming.courseName)
        assertEquals("א'", upcoming.moed)
        assertEquals(LocalDate.of(2027, 2, 5).toEpochDay(), upcoming.examDateEpochDay)
        assertEquals(ExamNotebookStatus.UPCOMING, upcoming.notebookStatus)
        assertEquals(ExamGradeStatus.PENDING, upcoming.gradeStatus)

        val unscheduled = current.rows[1]
        assertNull(unscheduled.examDateEpochDay)
        assertEquals(ExamNotebookStatus.NOT_SCANNED, unscheduled.notebookStatus)

        val gradedFinal = current.rows[2]
        assertEquals("מודלים חישוביים", gradedFinal.courseName)
        assertEquals(ExamNotebookStatus.AVAILABLE, gradedFinal.notebookStatus)
        assertEquals("exTESTTOKEN1==", gradedFinal.scanInputName)
        assertEquals("קובץ המחברת", gradedFinal.scanInputValue)
        assertEquals("74.4", gradedFinal.examGradeText)
        assertEquals(74.4, gradedFinal.examGradeValue!!, 0.001)
        assertEquals("75", gradedFinal.finalGradeText)
        assertEquals(75.0, gradedFinal.finalGradeValue!!, 0.001)
        assertEquals(ExamGradeStatus.GRADED, gradedFinal.gradeStatus)
        assertTrue(gradedFinal.publishedAtEpochMs > 0L)

        val viewing = current.rows[3]
        assertEquals(ExamNotebookStatus.LECTURER_VIEWING, viewing.notebookStatus)
        assertEquals(ExamGradeStatus.NOT_REPORTED, viewing.gradeStatus)

        val gradedQuiz = current.rows[4]
        assertEquals("בוחן 2", gradedQuiz.moed)
        assertEquals("55.7", gradedQuiz.examGradeText)
        assertNull(gradedQuiz.finalGradeText)
        assertEquals(ExamGradeStatus.GRADED, gradedQuiz.gradeStatus)

        val emptySummer = semesters[1]
        assertEquals("שנה\"ל תשפ''ו סמסטר קיץ", emptySummer.semesterTitle)
        assertTrue(emptySummer.rows.isEmpty())
    }

    @Test
    fun `parseTiflinkPdfForm extracts exam_php submit pair and expars and validates PDF magic header`() {
        val tiflinkHtml = """
            <form action="exam.php" method=POST>
              <input type=submit name="toopen:2:1" value="הורדה כקובץ PDF" class="buttonLongEntry">
              <input type="hidden" name="expars" value="FAKE_EXPARS_TOKEN_123">
            </form>
        """.trimIndent()
        val form = GezerExamsParsers.parseTiflinkPdfForm(tiflinkHtml)
        assertNotNull(form)
        assertEquals("exam.php", form!!.actionPath)
        assertEquals("toopen:2:1", form.submitName)
        assertEquals("הורדה כקובץ PDF", form.submitValue)
        assertEquals("FAKE_EXPARS_TOKEN_123", form.expars)

        assertTrue(GezerExamsParsers.isValidPdfHeader("%PDF-1.7\nbody".toByteArray()))
        assertEquals(0, GezerExamsParsers.findPdfHeaderOffset("%PDF-1.7\nbody".toByteArray()))

        // Live-verified BGU exam.php prefix: 0x20 0x0D 0x0A before %PDF-1.2
        val bguPrefixedPdf = byteArrayOf(0x20, 0x0D, 0x0A) + "%PDF-1.2\n%dhi9hklfrp25\n".toByteArray()
        assertEquals(3, GezerExamsParsers.findPdfHeaderOffset(bguPrefixedPdf))
        assertTrue(GezerExamsParsers.isValidPdfHeader(bguPrefixedPdf))

        assertFalse(GezerExamsParsers.isValidPdfHeader("<html>%PDF-1.2</html>".toByteArray()))
        assertEquals(-1, GezerExamsParsers.findPdfHeaderOffset("<html>error</html>".toByteArray()))
    }
}
