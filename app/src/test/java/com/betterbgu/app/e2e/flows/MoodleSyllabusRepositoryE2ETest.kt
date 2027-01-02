package com.betterbgu.app.e2e.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.network.MoodleRestException
import com.betterbgu.app.core.network.SyllabusLanguageState
import com.betterbgu.app.core.network.SyllabusParseException
import com.betterbgu.app.core.network.SyllabusStatus
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end repository + client + Room tests for BGU `local_syllabus_creator` integration:
 * - Discovery, bilingual caching, offline language switching, manual refresh invalidation
 * - Single-language auto-fallback (ID 903 pattern)
 * - Verified NOT_AVAILABLE vs malformed HTML SyllabusParseException (never falsely caching NOT_AVAILABLE)
 * - Cache preservation on parse errors, 404, and Akamai 403 WAF
 * - Sign-out data wiping (`clearAllUserData`)
 */
@RunWith(AndroidJUnit4::class)
class MoodleSyllabusRepositoryE2ETest {

    @get:Rule
    val e2e = E2EAppRule()

    @Test
    fun refreshCourseSyllabus_discoversCachesSwitchesLanguagesOfflineAndInvalidatesOnManualRefresh() = runBlocking {
        e2e.seedAuthenticatedSession()
        val repo = e2e.appContainer.repository

        // 1. Initial load discovers link from /course/view.php and fetches English (state=2)
        val firstRes = repo.refreshCourseSyllabus(BguFixtures.COURSE_OS_ID, forceRediscoverLink = true)
        assertTrue(firstRes.isSuccess)
        val firstEntity = firstRes.getOrThrow().entity
        assertEquals(SyllabusStatus.AVAILABLE, firstEntity.status)
        assertEquals(BguFixtures.SYLLABUS_OS_ID, firstEntity.syllabusId)
        assertEquals(SyllabusLanguageState.ENGLISH, firstEntity.activeLanguageState)
        assertEquals("3.5", firstEntity.creditsText)
        assertEquals(6, firstEntity.sectionsCount)
        assertNotNull(firstEntity.englishPayloadJson)
        assertNull(firstEntity.hebrewPayloadJson)

        // 2. Switching to uncached Hebrew fetches state=1 and keeps English cached too
        assertFalse(repo.selectCachedSyllabusLanguage(BguFixtures.COURSE_OS_ID, SyllabusLanguageState.HEBREW))
        val heRes = repo.refreshCourseSyllabus(
            BguFixtures.COURSE_OS_ID,
            preferredLanguageState = SyllabusLanguageState.HEBREW,
            forceRediscoverLink = false,
        )
        assertTrue(heRes.isSuccess)
        val heEntity = heRes.getOrThrow().entity
        assertEquals(SyllabusLanguageState.HEBREW, heEntity.activeLanguageState)
        assertNotNull(heEntity.hebrewPayloadJson)
        assertNotNull(heEntity.englishPayloadJson)

        // 3. Switching back to English hits Room cache with ZERO extra network calls
        val callsBeforeOfflineSwitch = e2e.moodleServer.recordedCalls.size
        assertTrue(repo.selectCachedSyllabusLanguage(BguFixtures.COURSE_OS_ID, SyllabusLanguageState.ENGLISH))
        assertEquals(callsBeforeOfflineSwitch, e2e.moodleServer.recordedCalls.size)
        val cachedAfterSwitch = repo.observeCourseSyllabus(BguFixtures.COURSE_OS_ID).first()
        assertEquals(SyllabusLanguageState.ENGLISH, cachedAfterSwitch?.activeLanguageState)

        // 4. Manual refresh re-discovers link, updates content, and clears stale alternate language cache
        e2e.moodleServer.syllabusHtmlOverride["${BguFixtures.SYLLABUS_OS_ID}:2"] =
            BguFixtures.englishSyllabusHtml(
                baseUrl = e2e.moodleServer.baseUrl,
                descriptionText = "Updated syllabus description after manual refresh.",
            )
        val refreshed = repo.refreshCourseSyllabus(
            BguFixtures.COURSE_OS_ID,
            preferredLanguageState = SyllabusLanguageState.ENGLISH,
            forceRediscoverLink = true,
        ).getOrThrow().entity
        val refreshedPayload = repo.parseCachedSyllabusPayload(refreshed.englishPayloadJson)
        assertTrue(refreshedPayload!!.blocks.any { it.textBody?.contains("Updated syllabus description") == true })
        assertNull("Manual refresh must clear stale alternate language cache", refreshed.hebrewPayloadJson)
    }

    @Test
    fun refreshCourseSyllabus_bilingualToggleWorksWhenHiddenCourseMarkerDiffersFromRenderedLanguage() = runBlocking {
        e2e.seedAuthenticatedSession()
        val baseUrl = e2e.moodleServer.baseUrl
        // Course defaults to Hebrew (state=1); English view (state=2) still has .course-detail.hidden == "he"
        e2e.moodleServer.syllabusLinkOverrideByCourseId[BguFixtures.COURSE_OS_ID] =
            "$baseUrl/local/syllabus_creator/syllabus_view.php?id=${BguFixtures.SYLLABUS_OS_ID}&amp;preview=1"
        e2e.moodleServer.syllabusHtmlOverride["${BguFixtures.SYLLABUS_OS_ID}:2"] =
            BguFixtures.englishSyllabusHtml(baseUrl = baseUrl)
                .replace("""<span class="course-detail-item">en</span>""", """<span class="course-detail-item">he</span>""")

        val repo = e2e.appContainer.repository

        // 1. Initial load -> Hebrew (RTL)
        val heEntity = repo.refreshCourseSyllabus(BguFixtures.COURSE_OS_ID, forceRediscoverLink = true).getOrThrow().entity
        assertEquals(SyllabusLanguageState.HEBREW, heEntity.activeLanguageState)
        assertTrue(repo.parseCachedSyllabusPayload(heEntity.hebrewPayloadJson)!!.isRtl)

        // 2. Switch to English (state=2) -> must store in englishPayloadJson (LTR) WITHOUT clobbering hebrewPayloadJson!
        val enEntity = repo.refreshCourseSyllabus(
            BguFixtures.COURSE_OS_ID,
            preferredLanguageState = SyllabusLanguageState.ENGLISH,
            forceRediscoverLink = false,
        ).getOrThrow().entity
        assertEquals(SyllabusLanguageState.ENGLISH, enEntity.activeLanguageState)
        assertNotNull(enEntity.englishPayloadJson)
        assertNotNull(enEntity.hebrewPayloadJson)
        assertFalse(repo.parseCachedSyllabusPayload(enEntity.englishPayloadJson)!!.isRtl)

        // 3. Switch back to Hebrew from cache -> instant offline switch, activeLanguageState flips back to HEBREW
        val callsBefore = e2e.moodleServer.recordedCalls.size
        assertTrue(repo.selectCachedSyllabusLanguage(BguFixtures.COURSE_OS_ID, SyllabusLanguageState.HEBREW))
        assertEquals(callsBefore, e2e.moodleServer.recordedCalls.size)
        val restoredHe = repo.observeCourseSyllabus(BguFixtures.COURSE_OS_ID).first()!!
        assertEquals(SyllabusLanguageState.HEBREW, restoredHe.activeLanguageState)
        assertTrue(repo.parseCachedSyllabusPayload(restoredHe.hebrewPayloadJson)!!.isRtl)
    }

    @Test
    fun refreshCourseSyllabus_autoFallsBackToAlternateLanguageForSingleLanguageCourse() = runBlocking {
        e2e.seedAuthenticatedSession()
        val baseUrl = e2e.moodleServer.baseUrl
        // Course links to Hebrew default (state=1) which returns ID 903 unavailable notice; state=2 has full English
        e2e.moodleServer.syllabusLinkOverrideByCourseId[BguFixtures.COURSE_OS_ID] =
            "$baseUrl/local/syllabus_creator/syllabus_view.php?id=${BguFixtures.SYLLABUS_SINGLE_LANG_ID}&amp;preview=1"

        val repo = e2e.appContainer.repository
        val initial = repo.refreshCourseSyllabus(BguFixtures.COURSE_OS_ID, forceRediscoverLink = true)
        assertTrue(initial.isSuccess)
        val entity = initial.getOrThrow().entity
        assertEquals(SyllabusStatus.AVAILABLE, entity.status)
        assertEquals(SyllabusLanguageState.ENGLISH, entity.activeLanguageState)
        val payload = repo.parseCachedSyllabusPayload(entity.englishPayloadJson)
        assertEquals("Writing Love in Renaissance England", payload?.title)

        // User explicitly taps Hebrew -> receives fallbackNotice and keeps cached English intact
        val heAttempt = repo.refreshCourseSyllabus(
            BguFixtures.COURSE_OS_ID,
            preferredLanguageState = SyllabusLanguageState.HEBREW,
            forceRediscoverLink = false,
        )
        assertTrue(heAttempt.isSuccess)
        assertNotNull(heAttempt.getOrThrow().fallbackNotice)
        assertEquals(SyllabusLanguageState.ENGLISH, heAttempt.getOrThrow().entity.activeLanguageState)
    }

    @Test
    fun refreshCourseSyllabus_marksNotAvailableOnlyForVerifiedCoursePageWithoutLink() = runBlocking {
        e2e.seedAuthenticatedSession()
        val repo = e2e.appContainer.repository

        // COURSE_ALGO_ID has a valid course page without any syllabus button
        val res = repo.refreshCourseSyllabus(BguFixtures.COURSE_ALGO_ID, forceRediscoverLink = true)
        assertTrue(res.isSuccess)
        val entity = res.getOrThrow().entity
        assertEquals(SyllabusStatus.NOT_AVAILABLE, entity.status)
        assertTrue(entity.lastSyncedAt > 0L)
        assertNull(entity.syllabusUrl)
    }

    @Test
    fun refreshCourseSyllabus_throwsParseErrorOnMalformedCoursePageAndNeverMarksNotAvailable() = runBlocking {
        e2e.seedAuthenticatedSession()
        e2e.moodleServer.malformedCourseViewIds.add(BguFixtures.COURSE_OS_ID)
        val repo = e2e.appContainer.repository

        val res = repo.refreshCourseSyllabus(BguFixtures.COURSE_OS_ID, forceRediscoverLink = true)
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull() is SyllabusParseException)
        assertNull(
            "Malformed course HTML must not be falsely cached as NOT_AVAILABLE",
            repo.observeCourseSyllabus(BguFixtures.COURSE_OS_ID).first(),
        )
    }

    @Test
    fun refreshCourseSyllabus_preservesExistingCacheWhenManualRefreshReturnsUnparseableHtmlOr404OrWaf() = runBlocking {
        e2e.seedAuthenticatedSession()
        val repo = e2e.appContainer.repository

        // Seed valid cached syllabus first
        val valid = repo.refreshCourseSyllabus(BguFixtures.COURSE_OS_ID, forceRediscoverLink = true).getOrThrow().entity
        assertEquals(SyllabusStatus.AVAILABLE, valid.status)

        // 1. Unparseable syllabus HTML on manual refresh -> fails with SyllabusParseException, keeps cache
        e2e.moodleServer.syllabusHtmlOverride["${BguFixtures.SYLLABUS_OS_ID}:2"] =
            "<html><body><div>Broken syllabus template</div></body></html>"
        val parseFail = repo.refreshCourseSyllabus(
            BguFixtures.COURSE_OS_ID,
            preferredLanguageState = SyllabusLanguageState.ENGLISH,
            forceRediscoverLink = true,
        )
        assertTrue(parseFail.isFailure)
        assertTrue(parseFail.exceptionOrNull() is SyllabusParseException)
        assertEquals(valid.englishPayloadJson, repo.observeCourseSyllabus(BguFixtures.COURSE_OS_ID).first()?.englishPayloadJson)
        e2e.moodleServer.syllabusHtmlOverride.clear()

        // 2. HTTP 404 on syllabus page -> fails cleanly, keeps cache
        e2e.moodleServer.syllabus404Ids.add(BguFixtures.SYLLABUS_OS_ID)
        val notFoundFail = repo.refreshCourseSyllabus(
            BguFixtures.COURSE_OS_ID,
            preferredLanguageState = SyllabusLanguageState.ENGLISH,
            forceRediscoverLink = true,
        )
        assertTrue(notFoundFail.isFailure)
        assertEquals(valid.englishPayloadJson, repo.observeCourseSyllabus(BguFixtures.COURSE_OS_ID).first()?.englishPayloadJson)
        e2e.moodleServer.syllabus404Ids.clear()

        // 3. Akamai 403 WAF -> throws MoodleRestException(isWafOrRateLimit = true), keeps cache
        e2e.moodleServer.failNextWithAkamai403(1)
        val wafFail = repo.refreshCourseSyllabus(
            BguFixtures.COURSE_OS_ID,
            preferredLanguageState = SyllabusLanguageState.ENGLISH,
            forceRediscoverLink = true,
        )
        assertTrue(wafFail.isFailure)
        val restErr = wafFail.exceptionOrNull() as? MoodleRestException
        assertNotNull(restErr)
        assertTrue(restErr!!.isWafOrRateLimit)
        assertEquals(valid.englishPayloadJson, repo.observeCourseSyllabus(BguFixtures.COURSE_OS_ID).first()?.englishPayloadJson)

        // 4. Sign-out cleanup wipes course_syllabi
        repo.clearAllUserData()
        assertNull(repo.observeCourseSyllabus(BguFixtures.COURSE_OS_ID).first())
    }
}
