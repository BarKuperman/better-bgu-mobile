package com.betterbgu.app.core.network

import com.betterbgu.app.core.security.AesGcmStringCipher
import com.betterbgu.app.core.security.StringCipher
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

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

private class InMemoryCookieKeyValueStore : CookieKeyValueStore {
    val entries = linkedMapOf<String, String>()

    override fun getString(key: String): String? = entries[key]

    override fun putEncryptedAndRemoveLegacy(
        ciphertextKey: String,
        ciphertext: String,
        ivKey: String,
        iv: String,
        legacyKey: String,
    ) {
        entries[ciphertextKey] = ciphertext
        entries[ivKey] = iv
        entries.remove(legacyKey)
    }

    override fun removeKeys(vararg keys: String) {
        for (key in keys) {
            entries.remove(key)
        }
    }
}

class MoodleCookieJarTest {

    private val moodleUrl = "https://moodle.bgu.ac.il/moodle/my/".toHttpUrl()
    private val otherHostUrl = "https://dn70lgttucvdk.cloudfront.net/ab/video.mp4".toHttpUrl()

    private fun generateTestAesKey(): SecretKey {
        val generator = KeyGenerator.getInstance("AES")
        generator.init(256)
        return generator.generateKey()
    }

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

    @Test
    fun `EncryptedCookiePersistence encrypts cookies at rest with AES-GCM and restores cleanly`() {
        val store = InMemoryCookieKeyValueStore()
        val key = generateTestAesKey()
        val cipher = AesGcmStringCipher { key }
        val persistence = EncryptedCookiePersistence(store, cipher)
        val future = System.currentTimeMillis() + 3_600_000L

        val jar = MoodleCookieJar(persistence)
        val secretCookie = Cookie.Builder()
            .name("MoodleSession")
            .value("SUPER_SECRET_SESSION_999")
            .hostOnlyDomain("moodle.bgu.ac.il")
            .path("/moodle")
            .expiresAt(future)
            .secure()
            .httpOnly()
            .build()
        jar.saveFromResponse(moodleUrl, listOf(secretCookie))

        // Verify raw store never contains plaintext cookie name or value
        assertNull(store.getString(EncryptedCookiePersistence.KEY_LEGACY_COOKIES))
        val storedValues = store.entries.values.joinToString("|")
        assertFalse(storedValues.contains("MoodleSession"))
        assertFalse(storedValues.contains("SUPER_SECRET_SESSION_999"))
        assertTrue(store.getString(EncryptedCookiePersistence.KEY_COOKIES_CIPHERTEXT)?.isNotBlank() == true)
        assertTrue(store.getString(EncryptedCookiePersistence.KEY_COOKIES_IV)?.isNotBlank() == true)

        // Restores across new MoodleCookieJar instance using same key
        val restoredJar = MoodleCookieJar(EncryptedCookiePersistence(store, cipher))
        assertTrue(restoredJar.hasCookie("MoodleSession"))
        assertEquals("SUPER_SECRET_SESSION_999", restoredJar.loadForRequest(moodleUrl).single().value)

        // Clear removes all encrypted entries
        restoredJar.clear()
        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun `EncryptedCookiePersistence migrates legacy plaintext cookies and deletes legacy key`() {
        val store = InMemoryCookieKeyValueStore()
        val future = System.currentTimeMillis() + 3_600_000L
        val legacyCookies = listOf(
            PersistedCookie(
                name = "PHPSESSID",
                value = "LEGACY_GEZER_SESSION",
                expiresAt = future,
                domain = "gezer1.bgu.ac.il",
                path = "/",
                secure = true,
                httpOnly = true,
                hostOnly = true,
            ),
        )
        store.entries[EncryptedCookiePersistence.KEY_LEGACY_COOKIES] = Json.encodeToString(legacyCookies)

        val key = generateTestAesKey()
        val persistence = EncryptedCookiePersistence(store, AesGcmStringCipher { key })
        val loaded = persistence.load()

        assertEquals(1, loaded.size)
        assertEquals("LEGACY_GEZER_SESSION", loaded.single().value)
        assertNull("Legacy plaintext key must be removed after migration", store.getString(EncryptedCookiePersistence.KEY_LEGACY_COOKIES))
        assertFalse(store.entries.values.joinToString("|").contains("LEGACY_GEZER_SESSION"))
        assertTrue(store.getString(EncryptedCookiePersistence.KEY_COOKIES_CIPHERTEXT)?.isNotBlank() == true)
    }

    @Test
    fun `EncryptedCookiePersistence fails closed on wrong key or crypto failure without writing plaintext`() {
        val store = InMemoryCookieKeyValueStore()
        val key1 = generateTestAesKey()
        val key2 = generateTestAesKey()
        val future = System.currentTimeMillis() + 3_600_000L
        val cookie = PersistedCookie(
            name = "MoodleSession",
            value = "SENSITIVE_VALUE",
            expiresAt = future,
            domain = "moodle.bgu.ac.il",
            path = "/",
            secure = true,
            httpOnly = true,
            hostOnly = true,
        )

        EncryptedCookiePersistence(store, AesGcmStringCipher { key1 }).save(listOf(cookie))
        assertTrue(store.entries.isNotEmpty())

        // Decrypting with different key fails closed and wipes corrupt ciphertext
        val loadedWithWrongKey = EncryptedCookiePersistence(store, AesGcmStringCipher { key2 }).load()
        assertTrue(loadedWithWrongKey.isEmpty())
        assertTrue(store.entries.isEmpty())

        // Crypto failure during save must never fall back to plaintext
        val brokenCipher = object : StringCipher {
            override fun encrypt(plaintext: String): Pair<String, String> = error("Keystore unavailable")
            override fun decrypt(ciphertextB64: String, ivB64: String): String = error("Keystore unavailable")
        }
        EncryptedCookiePersistence(store, brokenCipher).save(listOf(cookie))
        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun `MoodleHttpClient disables cross-scheme SSL redirects`() {
        val client = MoodleHttpClient.create(MoodleCookieJar())
        assertTrue(client.followRedirects)
        assertFalse(client.followSslRedirects)
    }

    @Test
    fun `ScopedImageCallFactory keeps Moodle cookies on Moodle origin and blocks third-party tracking cookies`() {
        val moodleServer = okhttp3.mockwebserver.MockWebServer()
        val externalServer = okhttp3.mockwebserver.MockWebServer()
        moodleServer.start()
        externalServer.start()
        try {
            val moodleBase = moodleServer.url("/moodle")
            val cookieJar = MoodleCookieJar()
            val moodleClient = MoodleHttpClient.create(cookieJar)
            val externalClient = moodleClient.newBuilder()
                .cookieJar(okhttp3.CookieJar.NO_COOKIES)
                .build()
            val scopedFactory = ScopedImageCallFactory(
                isMoodleOrigin = { url ->
                    url.scheme == moodleBase.scheme &&
                        url.host == moodleBase.host &&
                        url.port == moodleBase.port
                },
                moodleClient = moodleClient,
                externalClient = externalClient,
            )

            // 1. External image server tries to set a persistent tracking cookie
            externalServer.enqueue(
                okhttp3.mockwebserver.MockResponse()
                    .setResponseCode(200)
                    .addHeader("Set-Cookie", "tracker_id=evil_track_999; Path=/; Max-Age=86400")
                    .setBody("img"),
            )
            externalServer.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(200).setBody("img2"))

            val extUrl = externalServer.url("/pic.png")
            scopedFactory.newCall(okhttp3.Request.Builder().url(extUrl).build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            assertFalse("External tracker cookie must never enter MoodleCookieJar", cookieJar.hasCookie("tracker_id"))

            scopedFactory.newCall(okhttp3.Request.Builder().url(extUrl).build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            externalServer.takeRequest()
            val secondExtReq = externalServer.takeRequest()
            assertNull("Second external image request must send no cookies", secondExtReq.getHeader("Cookie"))

            // 2. Moodle-origin image server DOES save & receive Moodle cookies
            moodleServer.enqueue(
                okhttp3.mockwebserver.MockResponse()
                    .setResponseCode(200)
                    .addHeader("Set-Cookie", "MoodleSession=moodle_img_sess; Path=/moodle")
                    .setBody("thumb"),
            )
            moodleServer.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(200).setBody("thumb2"))

            val moodleThumbUrl = moodleServer.url("/moodle/local/video_directory/thumb.php?id=1")
            scopedFactory.newCall(okhttp3.Request.Builder().url(moodleThumbUrl).build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            assertTrue(cookieJar.hasCookie("MoodleSession"))

            scopedFactory.newCall(okhttp3.Request.Builder().url(moodleThumbUrl).build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            moodleServer.takeRequest()
            val secondMoodleReq = moodleServer.takeRequest()
            assertTrue(
                "Moodle image request should include MoodleSession cookie",
                secondMoodleReq.getHeader("Cookie").orEmpty().contains("MoodleSession=moodle_img_sess"),
            )
        } finally {
            moodleServer.shutdown()
            externalServer.shutdown()
        }
    }
}
