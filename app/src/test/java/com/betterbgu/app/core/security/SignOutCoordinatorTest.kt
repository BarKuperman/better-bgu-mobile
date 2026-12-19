package com.betterbgu.app.core.security

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class SignOutCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `signOut stops work before deleting app-private videos and files while keeping exported copies untouched`() = runTest {
        val videoRoot = tempFolder.newFolder("app_private_movies_BetterBGU")
        val nomedia = File(videoRoot, ".nomedia").apply { createNewFile() }
        val courseVideoDir = File(videoRoot, "68513").apply { mkdirs() }
        val partialVideo = File(courseVideoDir, "101_PRIMARY.mp4.part").apply { writeBytes(ByteArray(256) { 1 }) }
        val primaryVideo = File(courseVideoDir, "102_PRIMARY.mp4").apply { writeBytes(ByteArray(512) { 2 }) }
        val dualVideo = File(courseVideoDir, "102_DUAL.mp4").apply { writeBytes(ByteArray(512) { 3 }) }
        val subtitleVtt = File(courseVideoDir, "102_he.vtt").apply { writeText("WEBVTT\n\n00:00.000 --> 00:02.000\nשלום") }

        val courseFilesRoot = tempFolder.newFolder("app_private_course_files")
        val offlinePdf = File(File(courseFilesRoot, "68513").apply { mkdirs() }, "hw1.pdf")
            .apply { writeText("%PDF-1.7 offline") }

        val tempCacheDir = tempFolder.newFolder("app_private_attachments_cache")
        val cachedAttachment = File(tempCacheDir, "99_notes.pdf").apply { writeText("cached") }

        // User-exported copies in public Movies/Downloads must never be modified or deleted.
        val exportedMoviesDir = tempFolder.newFolder("public_Movies_BetterBGU_Algo")
        val exportedVideo = File(exportedMoviesDir, "Lecture 1.mp4").apply { writeText("exported-video-bytes") }
        val exportedDownloadsDir = tempFolder.newFolder("public_Downloads_BetterBGU_Algo")
        val exportedPdf = File(exportedDownloadsDir, "hw1.pdf").apply { writeText("exported-pdf-bytes") }

        val steps = mutableListOf<String>()
        var queuedWorkActive = true
        var dbHasRows = true
        var hasCredentials = true

        val appScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = SignOutCoordinator(
            appScope = appScope,
            actions = object : SignOutActions {
                override suspend fun stopBackgroundWork() {
                    steps += "stop_work"
                    queuedWorkActive = false
                }

                override suspend fun clearAppPrivateOfflineStorage() {
                    assertFalse("Background work must stop before deleting files", queuedWorkActive)
                    steps += "clear_storage"
                    DirectoryCleaner.clearDirectory(videoRoot, keepTopLevelNames = setOf(".nomedia"))
                    DirectoryCleaner.clearDirectory(courseFilesRoot, deleteDirectoryItself = true)
                    DirectoryCleaner.clearDirectory(tempCacheDir, deleteDirectoryItself = true)
                }

                override suspend fun clearDatabase() {
                    steps += "clear_db"
                    dbHasRows = false
                }

                override suspend fun clearAuthState() {
                    assertFalse("Database must be cleared before clearing auth state", dbHasRows)
                    steps += "clear_auth"
                    hasCredentials = false
                }
            },
        )

        val result = coordinator.signOut()
        assertTrue(result.isSuccess)
        assertEquals(listOf("stop_work", "clear_storage", "clear_db", "clear_auth"), steps)
        assertFalse(coordinator.isSigningOut.value)
        assertFalse(queuedWorkActive)
        assertFalse(dbHasRows)
        assertFalse(hasCredentials)

        // All app-private downloads, partials, subtitles, PDFs, and caches are removed; .nomedia kept.
        assertTrue(nomedia.exists())
        assertFalse(partialVideo.exists())
        assertFalse(primaryVideo.exists())
        assertFalse(dualVideo.exists())
        assertFalse(subtitleVtt.exists())
        assertFalse(courseVideoDir.exists())
        assertFalse(offlinePdf.exists())
        assertFalse(courseFilesRoot.exists())
        assertFalse(cachedAttachment.exists())
        assertFalse(tempCacheDir.exists())

        // User-exported copies remain completely untouched.
        assertTrue(exportedVideo.exists())
        assertEquals("exported-video-bytes", exportedVideo.readText())
        assertTrue(exportedPdf.exists())
        assertEquals("exported-pdf-bytes", exportedPdf.readText())
    }

    @Test
    fun `cleanup completes on appScope even if caller screen scope is cancelled mid-flight`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val steps = mutableListOf<String>()

        val coordinator = SignOutCoordinator(
            appScope = appScope,
            actions = object : SignOutActions {
                override suspend fun stopBackgroundWork() {
                    steps += "stop_work"
                    started.complete(Unit)
                    gate.await()
                }

                override suspend fun clearAppPrivateOfflineStorage() {
                    steps += "clear_storage"
                }

                override suspend fun clearDatabase() {
                    steps += "clear_db"
                }

                override suspend fun clearAuthState() {
                    steps += "clear_auth"
                }
            },
        )

        val screenScope = CoroutineScope(SupervisorJob() + dispatcher)
        screenScope.launch {
            coordinator.signOut()
        }

        // Let sign-out enter stopBackgroundWork and verify busy indicator is true.
        started.await()
        assertTrue(coordinator.isSigningOut.value)

        // Simulate SettingsScreen / SettingsViewModel disappearing while cleanup is still running.
        screenScope.cancel()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("stop_work", "clear_storage", "clear_db", "clear_auth"), steps)
        assertFalse(coordinator.isSigningOut.value)
    }

    @Test
    fun `storage deletion failure preserves db and auth state, resets busy indicator, and allows clean retry`() = runTest {
        val appScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        var shouldFailStorage = true
        val steps = mutableListOf<String>()

        val coordinator = SignOutCoordinator(
            appScope = appScope,
            actions = object : SignOutActions {
                override suspend fun stopBackgroundWork() {
                    steps += "stop_work"
                }

                override suspend fun clearAppPrivateOfflineStorage() {
                    steps += "clear_storage"
                    if (shouldFailStorage) {
                        throw IOException("Simulated locked video file")
                    }
                }

                override suspend fun clearDatabase() {
                    steps += "clear_db"
                }

                override suspend fun clearAuthState() {
                    steps += "clear_auth"
                }
            },
        )

        val firstAttempt = coordinator.signOut()
        assertTrue(firstAttempt.isFailure)
        assertEquals("Simulated locked video file", firstAttempt.exceptionOrNull()?.message)
        assertFalse(coordinator.isSigningOut.value)
        // Must NOT drop DB index or credentials when offline file cleanup failed.
        assertEquals(listOf("stop_work", "clear_storage"), steps)

        // Retry after the transient lock clears.
        shouldFailStorage = false
        steps.clear()
        val retryAttempt = coordinator.signOut()
        assertTrue(retryAttempt.isSuccess)
        assertFalse(coordinator.isSigningOut.value)
        assertEquals(listOf("stop_work", "clear_storage", "clear_db", "clear_auth"), steps)
    }

    @Test
    fun `concurrent signOut calls deduplicate into a single cleanup execution`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val executions = AtomicInteger(0)

        val coordinator = SignOutCoordinator(
            appScope = appScope,
            actions = object : SignOutActions {
                override suspend fun stopBackgroundWork() {
                    executions.incrementAndGet()
                    started.complete(Unit)
                    gate.await()
                }

                override suspend fun clearAppPrivateOfflineStorage() {}
                override suspend fun clearDatabase() {}
                override suspend fun clearAuthState() {}
            },
        )

        val call1 = async { coordinator.signOut() }
        started.await()
        val call2 = async { coordinator.signOut() }
        gate.complete(Unit)

        assertTrue(call1.await().isSuccess)
        assertTrue(call2.await().isSuccess)
        assertEquals(1, executions.get())
        assertFalse(coordinator.isSigningOut.value)
    }

    @Test
    fun `DirectoryCleaner throws IOException when a file cannot be removed`() {
        val parentDir = tempFolder.newFolder("readonly_parent")
        val nested = File(parentDir, "locked.mp4").apply { writeText("video") }
        val locked = parentDir.setWritable(false)
        try {
            // Skip permission assertion only if filesystem/user ignores POSIX read-only dir bit (e.g. root).
            if (locked && !parentDir.canWrite()) {
                var threw = false
                try {
                    DirectoryCleaner.clearDirectory(parentDir)
                } catch (_: IOException) {
                    threw = true
                }
                assertTrue("Expected IOException when file could not be deleted", threw)
                assertTrue(nested.exists())
            }
        } finally {
            parentDir.setWritable(true)
        }
    }

    @Test
    fun `clearLocalAccountData runs stop, storage, and database cleanup in order without clearing auth state`() = runTest {
        val steps = mutableListOf<String>()
        var authCleared = false
        val appScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = SignOutCoordinator(
            appScope = appScope,
            actions = object : SignOutActions {
                override suspend fun stopBackgroundWork() {
                    steps += "stop_work"
                }

                override suspend fun clearAppPrivateOfflineStorage() {
                    steps += "clear_storage"
                }

                override suspend fun clearDatabase() {
                    steps += "clear_db"
                }

                override suspend fun clearAuthState() {
                    authCleared = true
                    steps += "clear_auth"
                }
            },
        )

        val result = coordinator.clearLocalAccountData()
        assertTrue(result.isSuccess)
        assertEquals(listOf("stop_work", "clear_storage", "clear_db"), steps)
        assertFalse("clearLocalAccountData must not clear the newly verified session's auth state", authCleared)
        assertFalse(coordinator.isSigningOut.value)
    }
}
