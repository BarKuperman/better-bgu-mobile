package com.betterbgu.app.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalUrlPolicyTest {

    @Test
    fun `WEB_ONLY allows valid https and http URLs and rejects all other schemes`() {
        assertEquals(
            "https://moodle.bgu.ac.il/moodle/course/view.php?id=123",
            ExternalUrlPolicy.sanitizeAllowedUrl(
                "  https://moodle.bgu.ac.il/moodle/course/view.php?id=123  ",
                ExternalUrlKind.WEB_ONLY,
            ),
        )
        assertEquals(
            "http://example.org/notes.pdf",
            ExternalUrlPolicy.sanitizeAllowedUrl("http://example.org/notes.pdf", ExternalUrlKind.WEB_ONLY),
        )

        val blocked = listOf(
            "",
            "   ",
            "mailto:ta@bgu.ac.il",
            "tel:+97286461600",
            "zoommtg://zoom.us/join?confno=123",
            "intent://scan/#Intent;scheme=zxing;end",
            "file:///etc/hosts",
            "content://com.betterbgu.app.fileprovider/exam_scans/test.pdf",
            "javascript:alert(1)",
            "market://details?id=com.evil.app",
            "sms:+972501234567?body=hi",
            "whatsapp://send?text=hi",
            "https://",
            "https://example.org/line\nbreak",
        )
        for (url in blocked) {
            assertNull("Expected WEB_ONLY to reject: $url", ExternalUrlPolicy.sanitizeAllowedUrl(url, ExternalUrlKind.WEB_ONLY))
        }
    }

    @Test
    fun `WEB_OR_CONTACT allows web, mailto, and safe tel links while blocking USSD and unsafe schemes`() {
        assertEquals(
            "mailto:ta@bgu.ac.il",
            ExternalUrlPolicy.sanitizeAllowedUrl("mailto:ta@bgu.ac.il", ExternalUrlKind.WEB_OR_CONTACT),
        )
        assertEquals(
            "tel:+972-8-6461600",
            ExternalUrlPolicy.sanitizeAllowedUrl("tel:+972-8-6461600", ExternalUrlKind.WEB_OR_CONTACT),
        )
        assertEquals(
            "https://bgu.ac.il",
            ExternalUrlPolicy.sanitizeAllowedUrl("https://bgu.ac.il", ExternalUrlKind.WEB_OR_CONTACT),
        )

        val blocked = listOf(
            "mailto:",
            "mailto:not-an-email",
            "tel:",
            "tel:---",
            "tel:*#06#",
            "tel:*21*1234#",
            "intent://evil",
            "file:///data/data/com.betterbgu.app/databases/better_bgu.db",
            "content://com.betterbgu.app.fileprovider/course_files/1/a.pdf",
            "javascript:void(0)",
            "market://details?id=foo",
            "tg://resolve?domain=evil",
            "zoommtg://zoom.us/join?confno=123",
        )
        for (url in blocked) {
            assertNull("Expected WEB_OR_CONTACT to reject: $url", ExternalUrlPolicy.sanitizeAllowedUrl(url, ExternalUrlKind.WEB_OR_CONTACT))
        }
    }

    @Test
    fun `ZOOM_MEETING allows web and native Zoom schemes and rejects arbitrary schemes`() {
        assertEquals(
            "https://bgu-ac-il.zoom.us/j/1234567890",
            ExternalUrlPolicy.sanitizeAllowedUrl("https://bgu-ac-il.zoom.us/j/1234567890", ExternalUrlKind.ZOOM_MEETING),
        )
        assertEquals(
            "zoommtg://zoom.us/join?confno=1234567890",
            ExternalUrlPolicy.sanitizeAllowedUrl("zoommtg://zoom.us/join?confno=1234567890", ExternalUrlKind.ZOOM_MEETING),
        )
        assertEquals(
            "zoomus://zoom.us/join?confno=1234567890",
            ExternalUrlPolicy.sanitizeAllowedUrl("zoomus://zoom.us/join?confno=1234567890", ExternalUrlKind.ZOOM_MEETING),
        )

        val blocked = listOf(
            "zoommtg:",
            "intent://zoom.us/j/123",
            "market://details?id=us.zoom.videomeetings",
            "file:///sdcard/evil.apk",
            "mailto:host@bgu.ac.il",
            "tel:086461600",
        )
        for (url in blocked) {
            assertNull("Expected ZOOM_MEETING to reject: $url", ExternalUrlPolicy.sanitizeAllowedUrl(url, ExternalUrlKind.ZOOM_MEETING))
        }
    }

    @Test
    fun `isWebScheme identifies http and https only`() {
        assertTrue(ExternalUrlPolicy.isWebScheme("https://bgu.ac.il"))
        assertTrue(ExternalUrlPolicy.isWebScheme("HTTP://bgu.ac.il"))
        assertFalse(ExternalUrlPolicy.isWebScheme("mailto:a@bgu.ac.il"))
        assertFalse(ExternalUrlPolicy.isWebScheme("zoommtg://zoom.us/join"))
        assertFalse(ExternalUrlPolicy.isWebScheme("intent://foo"))
    }
}
