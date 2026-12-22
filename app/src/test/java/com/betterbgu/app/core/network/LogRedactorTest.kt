package com.betterbgu.app.core.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogRedactorTest {

    @Test
    fun `redacts query tokens, passwords, sesskeys, cookies, and JSON tokens`() {
        val raw = """
            POST /webservice/rest/server.php?wstoken=deadbeef123456&password=mySecret99&sesskey=Ab12Cd34Ef
            Cookie: MoodleSession=sess_xyz_987; other=ok
            Body: {"token":"tok_super_secret","privatetoken":"priv_secret","error":"invalidtoken"}
        """.trimIndent()

        val redacted = LogRedactor.redact(raw, maxLength = 1000)

        assertFalse(redacted.contains("deadbeef123456"))
        assertFalse(redacted.contains("mySecret99"))
        assertFalse(redacted.contains("Ab12Cd34Ef"))
        assertFalse(redacted.contains("sess_xyz_987"))
        assertFalse(redacted.contains("tok_super_secret"))
        assertFalse(redacted.contains("priv_secret"))
        assertTrue(redacted.contains("wstoken=[REDACTED]"))
        assertTrue(redacted.contains("MoodleSession=[REDACTED]"))
        assertTrue(redacted.contains(""""token":"[REDACTED]""""))
        assertTrue(redacted.contains("other=ok"))
        assertTrue(redacted.contains("invalidtoken"))
    }

    @Test
    fun `redacts Gezer ID, expars, PHPSESSID, ak_bmsc, and mm base64 tokens`() {
        val raw = """
            POST /meser/main.php username=student1&pass=secret&id=123456789&expars=SECRET_EXPARS_VAL
            Cookie: PHPSESSID=php_sess_abc123; ak_bmsc=akamai_secret_token_999
            Form: mmMjAyNjoyOjA6MjoyMDIxMjAxMToyOjI6MDkuMDguMjAyNg==
        """.trimIndent()

        val redacted = LogRedactor.redact(raw, maxLength = 1000)

        assertFalse(redacted.contains("123456789"))
        assertFalse(redacted.contains("SECRET_EXPARS_VAL"))
        assertFalse(redacted.contains("php_sess_abc123"))
        assertFalse(redacted.contains("akamai_secret_token_999"))
        assertFalse(redacted.contains("MjAyNjoyOjA6MjoyMDIxMjAxMToyOjI6MDkuMDguMjAyNg"))
        assertTrue(redacted.contains("id=[REDACTED]"))
        assertTrue(redacted.contains("expars=[REDACTED]"))
        assertTrue(redacted.contains("PHPSESSID=[REDACTED]"))
        assertTrue(redacted.contains("ak_bmsc=[REDACTED]"))
        assertTrue(redacted.contains("mm[REDACTED]"))
        assertFalse(redacted.contains("student1"))
        assertTrue(redacted.contains("username=[REDACTED]"))
    }

    @Test
    fun `redacts suffixed MoodleSession and MOODLEID1 cookies, auth headers, and escaped JSON secrets`() {
        val raw = """
            Cookie: MoodleSessionmoodle=sess_suffixed_456; MOODLEID1_bgu=remember_me_val; bm_sz=ak_bm_val
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.secret.sig
            Payload: {"password":"p@ss\"with\"quotes","token":"tok_abc"}
        """.trimIndent()

        val redacted = LogRedactor.redact(raw, maxLength = 1000)

        assertFalse(redacted.contains("sess_suffixed_456"))
        assertFalse(redacted.contains("remember_me_val"))
        assertFalse(redacted.contains("ak_bm_val"))
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(redacted.contains("p@ss"))
        assertFalse(redacted.contains("quotes"))
        assertFalse(redacted.contains("tok_abc"))
        assertTrue(redacted.contains("MoodleSessionmoodle=[REDACTED]"))
        assertTrue(redacted.contains("MOODLEID1_bgu=[REDACTED]"))
        assertTrue(redacted.contains("bm_sz=[REDACTED]"))
        assertTrue(redacted.contains("Authorization: Bearer [REDACTED]"))
        assertTrue(redacted.contains(""""password":"[REDACTED]""""))
    }

    @Test
    fun `redacts student PII from site info and error responses while keeping diagnostic fields`() {
        val raw = """
            Request: courseId=12345, userId=987654
            Response: {"sitename":"BGU Moodle","username":"dana_s","firstname":"Dana","lastname":"Cohen","fullname":"Dana Cohen","userid":987654,"idnumber":"312345678","email":"dana@post.bgu.ac.il","userpictureurl":"https://moodle.bgu.ac.il/pluginfile.php/9/user/icon/f1"}
            Contact: support_user@post.bgu.ac.il
        """.trimIndent()

        val redacted = LogRedactor.redact(raw, maxLength = 1000)

        assertFalse(redacted.contains("987654"))
        assertFalse(redacted.contains("dana_s"))
        assertFalse(redacted.contains("Dana"))
        assertFalse(redacted.contains("Cohen"))
        assertFalse(redacted.contains("312345678"))
        assertFalse(redacted.contains("dana@post.bgu.ac.il"))
        assertFalse(redacted.contains("support_user@post.bgu.ac.il"))
        assertFalse(redacted.contains("user/icon/f1"))
        // Diagnostic context remains intact
        assertTrue(redacted.contains("courseId=12345"))
        assertTrue(redacted.contains("BGU Moodle"))
        assertTrue(redacted.contains("[REDACTED_EMAIL]"))
    }
}
