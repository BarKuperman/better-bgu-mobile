package com.betterbgu.app.core.update

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppUpdateManagerTest {
    @get:Rule val temp = TemporaryFolder()
    private val server = MockWebServer()
    private lateinit var client: GitHubReleaseClient
    private var saved: String? = null
    private var time = 100L
    private val hash = "bef57ec7f53a6d40beb640a780a639c83bc29ac8a9816f1fc6c5c6dcd93c4721"
    private val release = requireNotNull(AppUpdateRules.latest("[${releaseJson()}]", "1.0.0"))

    @Before fun start() {
        server.start()
        client = GitHubReleaseClient(server.url("/releases").toString())
    }

    @After fun stop() = server.shutdown()

    private fun enqueue(body: String) = server.enqueue(MockResponse().setBody(body))

    private fun CoroutineScope.manager(installed: String = "1.0.0") = AppUpdateManager(
        this, installed, temp.root, { saved }, { saved = it },
        { file, _, expected -> if (!matchesChecksum(file, expected)) throw InvalidUpdate() },
        client, { time },
    )

    private suspend fun AppUpdateManager.await(condition: (UpdateState) -> Boolean) =
        withTimeout(5000) { state.first { it.loaded && condition(it) } }

    private suspend fun AppUpdateManager.loadRelease() {
        enterForeground()
        await { true }
        enqueue("[${releaseJson()}]")
        check()
        await { !it.checking && it.prefs.release != null }
    }

    @Test fun manualCheckWorksWithoutConsentAndDismissalIsPerVersion() = runBlocking {
        val manager = manager()
        manager.loadRelease()
        assertEquals(1, server.requestCount)
        manager.dismissCard()
        assertFalse(manager.state.value.showCard)
        enqueue("[${releaseJson(notes = "New notes")}]")
        manager.check()
        manager.await { !it.checking }
        assertEquals("New notes", manager.state.value.prefs.release?.notes)
        assertFalse(manager.state.value.showCard)
        manager.setEnabled(true)
        manager.leaveForeground()
        time += 86_400_000L
        enqueue("[${releaseJson("v2.0.0")}]")
        manager.enterForeground()
        manager.check()
        manager.await { !it.checking && it.showCard }
        assertEquals(3, server.requestCount)
        assertEquals("v2.0.0", manager.state.value.prefs.release?.tag)
    }

    @Test fun closingSheetKeepsDownloadAndRestartKeepsVerifiedApk() = runBlocking {
        val manager = manager()
        manager.loadRelease()
        enqueue("$hash  better-bgu-v1.10.0.apk")
        enqueue("abcdef")
        manager.showSheet(true)
        manager.install()
        manager.showSheet(false)
        assertFalse(manager.await { it.transfer == Transfer.READY }.launchInstaller)
        assertEquals("abcdef", manager.apk.readText())
        kotlinx.coroutines.yield()
        val restarted = manager()
        restarted.enterForeground()
        restarted.await { it.transfer == Transfer.READY }
        restarted.showSheet(true)
        restarted.install()
        restarted.await { it.launchInstaller }
        assertEquals(3, server.requestCount)
        val upgraded = manager("1.10.0")
        upgraded.await { true }
        assertFalse(manager.apk.exists())
        assertNull(upgraded.state.value.prefs.release)
    }

    @Test fun invalidBytesAreDiscardedBeforeInstallation() = runBlocking {
        val manager = manager()
        manager.loadRelease()
        enqueue("$hash  better-bgu-v1.10.0.apk")
        enqueue("wrong!")
        manager.showSheet(true)
        manager.install()
        val state = manager.await { it.problem != null }
        assertFalse(state.launchInstaller)
        assertFalse(manager.apk.exists())
        assertFalse(File(temp.root, "pending.apk").exists())
    }

    @Test fun backgroundPauseResumesOnlyRemainingBytesInSameProcess() = runBlocking {
        val manager = manager()
        manager.loadRelease()
        enqueue("$hash  better-bgu-v1.10.0.apk")
        server.enqueue(MockResponse().setBody("abcdef").throttleBody(3, 1, TimeUnit.SECONDS))
        manager.showSheet(true)
        manager.install()
        val partial = File(temp.root, "pending.apk")
        withTimeout(5000) { while (partial.length() < 3) delay(10) }
        manager.leaveForeground()
        assertEquals(Transfer.PAUSED, manager.state.value.transfer)
        assertEquals(3, server.requestCount)
        enqueue("$hash  better-bgu-v1.10.0.apk")
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 3-5/6").setBody("def"))
        manager.enterForeground()
        manager.await { it.launchInstaller }
        assertEquals("abcdef", manager.apk.readText())
        repeat(4) { server.takeRequest(1, TimeUnit.SECONDS) }
        assertEquals("bytes=3-", server.takeRequest(1, TimeUnit.SECONDS)?.getHeader("Range"))
    }

    @Test fun permissionDenialRetainsVerifiedFileButNewReleaseRemovesIt() = runBlocking {
        val manager = manager()
        manager.loadRelease()
        enqueue("$hash  better-bgu-v1.10.0.apk")
        enqueue("abcdef")
        manager.showSheet(true)
        manager.install()
        manager.await { it.launchInstaller }
        manager.installerHandled("Permission needed")
        assertEquals(Transfer.READY, manager.state.value.transfer)
        assertTrue(manager.apk.isFile)
        enqueue("[${releaseJson("v2.0.0")}]")
        manager.check()
        manager.await { !it.checking }
        assertFalse(manager.apk.exists())
        assertEquals(Transfer.IDLE, manager.state.value.transfer)
        assertFalse(manager.state.value.launchInstaller)
    }

    @Test fun corruptChecksumAndNetworkFailureCannotOpenInstaller() = runBlocking {
        val manager = manager()
        manager.loadRelease()
        manager.showSheet(true)
        enqueue("invalid")
        manager.install()
        assertFalse(manager.await { it.problem != null }.launchInstaller)
        server.enqueue(MockResponse().setResponseCode(503))
        manager.install()
        assertFalse(manager.await { it.problem != null }.launchInstaller)
        assertFalse(manager.apk.exists())
    }

    @Test fun coldLaunchDropsPartialWithoutResuming() = runBlocking {
        val part = temp.newFile("pending.apk").apply { writeText("abc") }
        val manager = manager()
        manager.enterForeground()
        manager.await { true }
        assertFalse(part.exists())
        assertEquals(0, server.requestCount)
    }

    @Test fun partialResponsesValidateOffsetsAndFullResponsesRestart() = runBlocking {
        val part = temp.newFile().apply { writeText("abc") }
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 3-5/6").setBody("def"))
        client.download(release, part) {}
        assertEquals("bytes=3-", server.takeRequest().getHeader("Range"))
        assertEquals("abcdef", part.readText())
        part.writeText("old")
        enqueue("abcdef")
        client.download(release, part) {}
        assertEquals("abcdef", part.readText())
        part.writeText("old")
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 1-5/6").setBody("bcdef"))
        assertTrue(runCatching { client.download(release, part) {} }.exceptionOrNull() is InvalidUpdate)
        assertEquals("old", part.readText())
    }

    @Test fun rateLimitsAreQuietUnlessManual() = runBlocking {
        val manager = manager()
        manager.enterForeground()
        manager.await { true }
        server.enqueue(MockResponse().setResponseCode(429))
        manager.setEnabled(true)
        assertNull(manager.await { !it.checking }.checkResult)
        server.enqueue(MockResponse().setResponseCode(403))
        manager.check()
        assertNotNull(manager.await { !it.checking }.checkResult)
    }
}
