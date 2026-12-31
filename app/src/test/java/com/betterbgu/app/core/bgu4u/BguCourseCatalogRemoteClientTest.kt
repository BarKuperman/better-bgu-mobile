package com.betterbgu.app.core.bgu4u

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class BguCourseCatalogRemoteClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    @Test
    fun fetchesCampusCatalogAndSendsEtagOnNotModified() = runBlocking {
        val payload = """
            {"v":1,"campus":4,"generatedAt":"2026-12-31","minYear":2015,"maxYear":2027,"depts":{"101":"פסיכולוגיה"},"courses":[{"c":"101.1.0027","n":"פסיכולוגיה ניסויית","t":[20261]}]}
        """.trimIndent()
        val gzBytes = gzip(payload)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-eilat-1\"")
                .setBody(Buffer().write(gzBytes)),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(304)
                .addHeader("ETag", "\"etag-eilat-1\""),
        )

        val client = BguCourseCatalogRemoteClient(
            baseUrl = server.url("/catalog-data").toString(),
            enforceGitHubHost = false,
        )

        val first = client.fetchCampusCatalog(BguCampus.EILAT, etag = null)
        assertTrue(first is CatalogFetchResult.Updated)
        val updated = first as CatalogFetchResult.Updated
        assertEquals("\"etag-eilat-1\"", updated.etag)
        val parsed = BguCourseCatalogParser.parseGzip(updated.gzipBytes, BguCampus.EILAT)
        assertEquals("101.1.0027", parsed.courses.first().courseCode)

        val req1 = server.takeRequest()
        assertEquals("/catalog-data/bgu_catalog_eilat.json.gz", req1.path)
        assertEquals(null, req1.getHeader("If-None-Match"))

        val second = client.fetchCampusCatalog(BguCampus.EILAT, etag = updated.etag)
        assertTrue(second is CatalogFetchResult.NotModified)
        val req2 = server.takeRequest()
        assertEquals("\"etag-eilat-1\"", req2.getHeader("If-None-Match"))
    }

    @Test
    fun returnsNotAvailableOn404() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        val client = BguCourseCatalogRemoteClient(
            baseUrl = server.url("/catalog-data").toString(),
            enforceGitHubHost = false,
        )

        val result = client.fetchCampusCatalog(BguCampus.BEER_SHEVA, etag = null)
        assertEquals(CatalogFetchResult.NotAvailable, result)
    }
}
