package com.betterbgu.app.core.network

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeCookiePersistence : CookiePersistence {
    var saved: List<PersistedCookie> = emptyList()
    override fun load(): List<PersistedCookie> = saved
    override fun save(cookies: List<PersistedCookie>) {
        saved = cookies
    }

    override fun clear() {
        saved = emptyList()
    }
}

class MoodleCookieJarTest {

    private val moodleUrl = "https://moodle.bgu.ac.il/moodle/my/".toHttpUrl()
    private val otherHostUrl = "https://dn70lgttucvdk.cloudfront.net/ab/video.mp4".toHttpUrl()

    @Test
    fun `saves and loads matching host cookies without leaking to other hosts`() {
        val persistence = FakeCookiePersistence()
        val jar = MoodleCookieJar(persistence)
        val future = System.currentTimeMillis() + 3_600_000L

        val sessionCookie = Cookie.Builder()
            .name("MoodleSession")
            .value("abc123session")
            .domain("moodle.bgu.ac.il")
            .path("/moodle")
            .expiresAt(future)
            .secure()
            .httpOnly()
            .build()

        jar.saveFromResponse(moodleUrl, listOf(sessionCookie))

        assertTrue(jar.hasCookie("MoodleSession"))
        val loaded = jar.loadForRequest(moodleUrl)
        assertEquals(1, loaded.size)
        assertEquals("abc123session", loaded[0].value)

        // Must NOT send MoodleSession to CloudFront CDN
        assertTrue(jar.loadForRequest(otherHostUrl).isEmpty())

        // Persists across new MoodleCookieJar instance
        val restoredJar = MoodleCookieJar(persistence)
        assertTrue(restoredJar.hasCookie("MoodleSession"))
        assertEquals("abc123session", restoredJar.loadForRequest(moodleUrl).first().value)
    }

    @Test
    fun `overwrites cookie on relogin and evicts deleted or expired cookies`() {
        val persistence = FakeCookiePersistence()
        val jar = MoodleCookieJar(persistence)
        val future = System.currentTimeMillis() + 3_600_000L

        val oldCookie = Cookie.Builder()
            .name("MoodleSession")
            .value("old_val")
            .hostOnlyDomain("moodle.bgu.ac.il")
            .path("/moodle")
            .expiresAt(future)
            .build()
        jar.saveFromResponse(moodleUrl, listOf(oldCookie))

        val newCookie = Cookie.Builder()
            .name("MoodleSession")
            .value("new_val")
            .hostOnlyDomain("moodle.bgu.ac.il")
            .path("/moodle")
            .expiresAt(future)
            .build()
        jar.saveFromResponse(moodleUrl, listOf(newCookie))

        assertEquals(1, jar.loadForRequest(moodleUrl).size)
        assertEquals("new_val", jar.loadForRequest(moodleUrl).first().value)

        // Server signals deletion via value="deleted"
        val deletedCookie = Cookie.Builder()
            .name("MoodleSession")
            .value("deleted")
            .hostOnlyDomain("moodle.bgu.ac.il")
            .path("/moodle")
            .expiresAt(future)
            .build()
        jar.saveFromResponse(moodleUrl, listOf(deletedCookie))

        assertFalse(jar.hasCookie("MoodleSession"))
        assertTrue(jar.loadForRequest(moodleUrl).isEmpty())
        assertTrue(persistence.saved.isEmpty())
    }

    @Test
    fun `clear removes all cookies from memory and persistence`() {
        val persistence = FakeCookiePersistence()
        val jar = MoodleCookieJar(persistence)
        val future = System.currentTimeMillis() + 3_600_000L

        val cookie = Cookie.Builder()
            .name("MoodleSession")
            .value("xyz")
            .hostOnlyDomain("moodle.bgu.ac.il")
            .path("/")
            .expiresAt(future)
            .build()
        jar.saveFromResponse(moodleUrl, listOf(cookie))
        assertTrue(jar.hasCookie("MoodleSession"))

        jar.clear()
        assertFalse(jar.hasCookie("MoodleSession"))
        assertTrue(persistence.saved.isEmpty())
    }
}
