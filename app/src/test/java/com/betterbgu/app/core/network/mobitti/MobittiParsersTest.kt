package com.betterbgu.app.core.network.mobitti

import com.betterbgu.app.core.network.LogRedactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

class MobittiParsersTest {

    @Test
    fun xmlBuilder_escapesSpecialXmlCharactersInCredentials() {
        val xml = MobittiXmlBuilder.buildLoginRequestXml(
            username = "stu&1<test>",
            password = """P@ss&<>"'123""",
            deviceId = "0123456789abcdef",
            usingStoredCredentials = true,
        )

        assertTrue(xml.contains("<club>56</club>"))
        assertTrue(xml.contains("<role_id>1</role_id>"))
        assertTrue(xml.contains("<api_version>44</api_version>"))
        assertTrue(xml.contains("<login_name>stu&amp;1&lt;test&gt;</login_name>"))
        assertTrue(xml.contains("<pass>P@ss&amp;&lt;&gt;&quot;&apos;123</pass>"))
        assertTrue(xml.contains("<usingStoredCredentials>true</usingStoredCredentials>"))
    }

    @Test
    fun parseLoginResponse_parsesSuccessAndErrorCodes() {
        val okXml = """
            <?xml version="1.0" encoding="utf-8" ?>
            <app>
              <result>
                <ret_code>0</ret_code>
                <text></text>
              </result>
              <data>
                <id>11111111-2222-3333-4444-555555555555</id>
                <name>ישראל ישראלי</name>
                <user_id>student1</user_id>
                <relogin_timeout>15</relogin_timeout>
                <club_id>256</club_id>
              </data>
            </app>
        """.trimIndent()

        val ok = MobittiParsers.parseLoginResponse(okXml)
        assertEquals(0, ok.retCode)
        assertEquals("11111111-2222-3333-4444-555555555555", ok.token)
        assertEquals("ישראל ישראלי", ok.studentName)
        assertEquals("student1", ok.userId)
        assertEquals(15, ok.reloginTimeoutMinutes)
        assertEquals(256, ok.clubId)

        val badCredsXml = """
            <?xml version="1.0" encoding="utf-8" ?>
            <app>
              <result>
                <ret_code>13</ret_code>
                <text>שם משתמש או סיסמה שגויים</text>
              </result>
            </app>
        """.trimIndent()

        val bad = MobittiParsers.parseLoginResponse(badCredsXml)
        assertEquals(MobittiConstants.RET_CODE_INVALID_CREDENTIALS, bad.retCode)
        assertEquals("שם משתמש או סיסמה שגויים", bad.errorText)
        assertEquals("", bad.token)
    }

    @Test
    fun parseExamsListResponse_handlesAssignedAndUnassignedTrailingSpaceRooms() {
        val json = """
            {
              "status": { "errorCode": "", "errorMessage": "", "developerErrorMessage": "" },
              "data": [
                {
                  "id": "1",
                  "name": "אלגוריתמים",
                  "term": "א'",
                  "type": "1",
                  "date": "25/02/2027",
                  "startTime": "09:00",
                  "endTime": null,
                  "room": "חדר 201",
                  "building": "בנין 34",
                  "campus": "מרכז",
                  "lastUpdatedDate": "20/02/2027",
                  "lastUpdatedTime": "14:10",
                  "registeredToExam": true
                },
                {
                  "id": "2",
                  "name": "מערכות הפעלה",
                  "term": "ב׳",
                  "type": "1",
                  "date": "03/03/2027",
                  "startTime": "13:30",
                  "endTime": "16:30",
                  "room": "טרם נקבע מקום ",
                  "building": "טרם נקבע מקום ",
                  "campus": "",
                  "registeredToExam": false
                }
              ],
              "displayType": 1
            }
        """.trimIndent()

        val exams = MobittiParsers.parseExamsListResponse(json)
        assertEquals(2, exams.size)

        val first = exams[0]
        assertEquals("אלגוריתמים", first.courseName)
        assertEquals("א'", first.term)
        assertEquals(LocalDate.of(2027, 2, 25).toEpochDay(), first.examDateEpochDay)
        assertEquals("09:00", first.startTime)
        assertNull(first.endTime)
        assertEquals("חדר 201", first.room)
        assertEquals("בנין 34", first.building)
        assertEquals("מרכז", first.campus)
        assertTrue(first.isRoomAssigned)
        assertTrue(first.registeredToExam)
        assertEquals("20/02/2027 14:10", first.lastUpdatedText)

        val second = exams[1]
        assertEquals("מערכות הפעלה", second.courseName)
        assertEquals("ב'", second.term)
        assertEquals("13:30", second.startTime)
        assertEquals("16:30", second.endTime)
        assertNull(second.room)
        assertNull(second.building)
        assertNull(second.campus)
        assertEquals(MobittiConstants.UNASSIGNED_ROOM_MARKER, second.roomRaw)
        assertFalse(second.isRoomAssigned)
        assertNotEquals(first.stableId, second.stableId)
    }

    @Test
    fun parseExamsListResponse_throwsSessionExpiredOnEr1004() {
        val json = """
            {
              "status": { "errorCode": "er1004", "errorMessage": "Invalid token", "developerErrorMessage": "" },
              "data": null
            }
        """.trimIndent()

        try {
            MobittiParsers.parseExamsListResponse(json)
            fail("Expected MobittiAuthException for er1004")
        } catch (err: MobittiAuthException) {
            assertTrue(err.isSessionExpired)
        }
    }

    @Test
    fun parseClientMessagesResponse_parsesFieldsOrderLocalizedFallbackAndAcademicTypo() {
        val json = """
            {
              "status": { "errorCode": "", "errorMessage": "", "developerErrorMessage": "" },
              "data": [
                {
                  "messageId": "9001",
                  "sender": "מדור בחינות",
                  "title": "שיבוץ חדרי בחינה",
                  "htmlContent": null,
                  "time": "2027-01-01 10:30",
                  "fields": [
                    {
                      "id": "f2",
                      "type": "image",
                      "data": "https://cfacademic.mobitti.com/prod/BGU/646/map.png",
                      "desc": "image",
                      "order": 2,
                      "imageLink": "https://in.bgu.ac.il/exams"
                    },
                    {
                      "id": "f1",
                      "type": "text",
                      "data": "",
                      "messageLangsData": [
                        { "lang": "he", "title": "", "message": "<p>שלום <b>סטודנט</b>, חדר הבחינה פורסם.</p>" }
                      ],
                      "desc": "text",
                      "order": 1,
                      "imageLink": ""
                    },
                    {
                      "id": "f3",
                      "type": "image",
                      "data": "javascript:alert(1)",
                      "desc": "bad",
                      "order": 3,
                      "imageLink": "javascript:void(0)"
                    }
                  ],
                  "mobittiMessage": true,
                  "acdemicMessage": true,
                  "pinToTop": true,
                  "readByUser": false,
                  "idToDelete": "9001"
                }
              ],
              "offset": {
                "endOfSearch": false,
                "currentOffset": 20
              }
            }
        """.trimIndent()

        val page = MobittiParsers.parseClientMessagesResponse(json)
        assertFalse(page.endOfSearch)
        assertEquals(20, page.nextOffset)
        assertEquals(1, page.messages.size)

        val msg = page.messages.single()
        assertEquals("9001", msg.messageId)
        assertEquals("מדור בחינות", msg.sender)
        assertEquals("שיבוץ חדרי בחינה", msg.title)
        assertTrue(msg.sentAtEpochMs > 0L)
        assertTrue(msg.isAcademicMessage)
        assertTrue(msg.isPinned)
        assertFalse(msg.readByUserOnServer)
        // Only valid text + https image survive; javascript: image is stripped; order is sorted 1 -> 2.
        assertEquals(2, msg.fields.size)
        assertEquals("text", msg.fields[0].type)
        assertEquals("image", msg.fields[1].type)
        assertEquals("https://cfacademic.mobitti.com/prod/BGU/646/map.png", msg.fields[1].data)
        assertEquals("https://in.bgu.ac.il/exams", msg.fields[1].imageLink)
        assertTrue(msg.bodyHtml.contains("חדר הבחינה פורסם"))
        assertEquals("שלום סטודנט, חדר הבחינה פורסם.", msg.bodyPreview)
    }

    @Test
    fun logRedactor_scrubsMobittiSecretsAndXmlCredentials() {
        val raw = "POST appRequest=<app><login_name>alice</login_name><pass>S3cr3t!</pass>" +
            "<device_id>0123456789abcdef</device_id></app> token=uuid-1234 studentId=123456789"
        val redacted = LogRedactor.redact(raw, maxLength = 500)

        assertFalse(redacted.contains("S3cr3t!"))
        assertFalse(redacted.contains("alice"))
        assertFalse(redacted.contains("0123456789abcdef"))
        assertFalse(redacted.contains("uuid-1234"))
        assertFalse(redacted.contains("123456789"))
    }
}
