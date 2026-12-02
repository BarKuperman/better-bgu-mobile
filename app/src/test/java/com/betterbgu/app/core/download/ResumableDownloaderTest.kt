package com.betterbgu.app.core.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

class ResumableDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var downloader: ResumableDownloader

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        downloader = ResumableDownloader(OkHttpClient(), progressIntervalMs = 0L)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `initial download writes part file and atomically renames to final mp4`() = runTest {
        val payload = ByteArray(1024) { (it % 251).toByte() }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload)),
        )

        val partFile = File(tempFolder.root, "100_primary.mp4.part")
        val finalFile = File(tempFolder.root, "100_primary.mp4")

        val outcome = downloader.download(
            url = server.url("/video.mp4").toString(),
            partFile = partFile,
            finalFile = finalFile,
        )

        assertFalse(partFile.exists())
        assertTrue(finalFile.exists())
        assertEquals(payload.size.toLong(), outcome.bytesDownloaded)
        assertEquals(payload.size.toLong(), outcome.totalBytes)
        assertArrayEquals(payload, finalFile.readBytes())

        val recorded = server.takeRequest()
        assertEquals(null, recorded.getHeader("Range"))
    }

    @Test
    fun `partial file resumes via Range header on 206 Partial Content`() = runTest {
        val fullPayload = ByteArray(2000) { ((it * 7) % 256).toByte() }
        val existingPrefix = fullPayload.copyOfRange(0, 750)
        val remainingSuffix = fullPayload.copyOfRange(750, 2000)

        val partFile = File(tempFolder.root, "200_primary.mp4.part").apply {
            writeBytes(existingPrefix)
        }
        val finalFile = File(tempFolder.root, "200_primary.mp4")

        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("Content-Range", "bytes 750-1999/2000")
                .setBody(Buffer().write(remainingSuffix)),
        )

        val outcome = downloader.download(
            url = server.url("/video2.mp4").toString(),
            partFile = partFile,
            finalFile = finalFile,
        )

        val recorded = server.takeRequest()
        assertEquals("bytes=750-", recorded.getHeader("Range"))
        assertFalse(partFile.exists())
        assertTrue(finalFile.exists())
        assertEquals(2000L, outcome.bytesDownloaded)
        assertEquals(2000L, outcome.totalBytes)
        assertArrayEquals(fullPayload, finalFile.readBytes())
    }

    @Test
    fun `falls back cleanly and resets part file when server ignores Range with 200 OK`() = runTest {
        val freshPayload = "FRESH_FULL_MP4_PAYLOAD_0123456789".toByteArray()
        val partFile = File(tempFolder.root, "300_primary.mp4.part").apply {
            writeBytes("STALE_PREFIX".toByteArray())
        }
        val finalFile = File(tempFolder.root, "300_primary.mp4")

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(freshPayload)),
        )

        val outcome = downloader.download(
            url = server.url("/video3.mp4").toString(),
            partFile = partFile,
            finalFile = finalFile,
        )

        val recorded = server.takeRequest()
        assertEquals("bytes=12-", recorded.getHeader("Range"))
        assertFalse(partFile.exists())
        assertTrue(finalFile.exists())
        assertEquals(freshPayload.size.toLong(), outcome.bytesDownloaded)
        assertArrayEquals(freshPayload, finalFile.readBytes())
    }

    @Test
    fun `cancellation with deletePartOnCancel cleans up partial file`() = runTest {
        val slowPayload = ByteArray(128 * 1024) { 42 }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .throttleBody(1024, 50, TimeUnit.MILLISECONDS)
                .setBody(Buffer().write(slowPayload)),
        )

        val partFile = File(tempFolder.root, "400_primary.mp4.part")
        val finalFile = File(tempFolder.root, "400_primary.mp4")
        var caughtCancel = false

        val job = launch {
            try {
                downloader.download(
                    url = server.url("/slow.mp4").toString(),
                    partFile = partFile,
                    finalFile = finalFile,
                    deletePartOnCancel = true,
                ) { downloaded, _ ->
                    if (downloaded > 0L) {
                        throw CancellationException("User canceled download")
                    }
                }
            } catch (_: CancellationException) {
                caughtCancel = true
            }
        }
        job.join()

        assertTrue(caughtCancel)
        assertFalse(partFile.exists())
        assertFalse(finalFile.exists())
    }
}
