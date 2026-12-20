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
    }
}
