package com.betterbgu.app.e2e.flows

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilText
import com.betterbgu.app.feature.player.PlayerSubtitleOption
import com.betterbgu.app.feature.player.PlayerTranscriptPanel
import com.betterbgu.app.feature.player.TranscriptCue
import com.betterbgu.app.feature.player.TranscriptLoader
import com.betterbgu.app.feature.player.TranscriptPanelMode
import com.betterbgu.app.feature.player.TranscriptParser
import com.betterbgu.app.feature.player.TranscriptUiState
import com.betterbgu.app.ui.theme.BetterBguTheme
import kotlinx.coroutines.runBlocking
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class PlayerTranscriptE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun transcriptLoader_respectsMoodleOriginCookieIsolation_andSupportsOfflineVttFiles() {
        e2e.seedAuthenticatedSession()

        val externalServer = MockWebServer()
        externalServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return MockResponse()
                    .setResponseCode(200)
                    .setBody("WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nExternal CDN caption\n")
            }
        }
        externalServer.start()

        val moodleSubServer = MockWebServer()
        moodleSubServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return MockResponse()
                    .setResponseCode(200)
                    .setBody("WEBVTT\n\n00:00:05.000 --> 00:00:09.000\nפרופ׳ דנה כהן: שלום ממודל\n")
            }
        }
        moodleSubServer.start()

        val localVtt = File(e2e.application.filesDir, "offline_sub_test.vtt").apply {
            writeText("WEBVTT\n\n00:01:00.000 --> 00:01:05.000\nOffline lecture line\n")
        }

        try {
            val moodleClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().header("Cookie", "MoodleSession=secret_session").build())
                }
                .build()
            val externalClient = OkHttpClient.Builder()
                .cookieJar(CookieJar.NO_COOKIES)
                .build()

            val moodleBasePrefix = moodleSubServer.url("/").toString()
            val loader = TranscriptLoader(
                moodleHttpClient = moodleClient,
                externalHttpClient = externalClient,
                isSameMoodleOrigin = { url -> url.startsWith(moodleBasePrefix) },
            )

            // 1. Same-origin Moodle caption receives authenticated client cookies
            val moodleVtt = runBlocking {
                loader.loadRawWebVtt(Uri.parse(moodleSubServer.url("/moodle/local/video_directory/subs.php?id=55001").toString()))
            }
            assertTrue(moodleVtt.contains("שלום ממודל"))
            val moodleReq = moodleSubServer.takeRequest()
            assertEquals("MoodleSession=secret_session", moodleReq.getHeader("Cookie"))

            // 2. Non-Moodle URL uses cookie-less external client (never leaks MoodleSession)
            val extVtt = runBlocking {
                loader.loadRawWebVtt(Uri.parse(externalServer.url("/captions.vtt").toString()))
            }
            assertTrue(extVtt.contains("External CDN caption"))
            val extReq = externalServer.takeRequest()
            assertNull("Moodle cookies must never leak to external hosts", extReq.getHeader("Cookie"))

            // 3. Offline file:// VTT loads directly from disk
            val offlineVtt = runBlocking { loader.loadRawWebVtt(Uri.fromFile(localVtt)) }
            assertTrue(offlineVtt.contains("Offline lecture line"))
        } finally {
            localVtt.delete()
            externalServer.shutdown()
            moodleSubServer.shutdown()
        }
    }

    @Test
    fun playerTranscriptPanel_searchesHebrewAndEnglish_stepsMatches_seeksAndCopiesQuotes() {
        val rawHeVtt = """
            WEBVTT

            00:02:15.000 --> 00:02:22.000
            פרופ׳ דנה כהן: ברוכים הבאים להרצאה על Deadlock במערכות הפעלה.

            00:08:14.000 --> 00:08:25.000
            פרופ׳ דנה כהן: בתרגיל תשפ״ז נממש מניעת Deadlock עם סמפורים.

            00:15:00.000 --> 00:15:10.000
            פרופ׳ דנה כהן: נסכם את אלגוריתם הבנקאי.
        """.trimIndent()

        val rawEnVtt = """
            WEBVTT

            00:02:15.000 --> 00:02:22.000
            Welcome to the Deadlock lecture in Operating Systems.
        """.trimIndent()

        val heCues = TranscriptParser.parseWebVtt(rawHeVtt, hideSpeakerNames = true, mergeMicroCues = false)
        val enCues = TranscriptParser.parseWebVtt(rawEnVtt, hideSpeakerNames = true, mergeMicroCues = false)
        val tracks = listOf(
            PlayerSubtitleOption("he_0", "עברית", "he", Uri.parse("file:///he.vtt"), true),
            PlayerSubtitleOption("en_1", "English", "en", Uri.parse("file:///en.vtt"), false),
        )

        var transcriptState by mutableStateOf(
            TranscriptUiState(
                isOpen = true,
                selectedTrackId = "he_0",
                cues = heCues,
            ),
        )
        var currentPositionMs by mutableLongStateOf(135_000L)
        val seekTargets = mutableListOf<Long>()
        val copiedCues = mutableListOf<TranscriptCue>()

        composeRule.setContent {
            BetterBguTheme(forceDark = true) {
                PlayerTranscriptPanel(
                    transcript = transcriptState,
                    subtitles = tracks,
                    currentPositionMs = currentPositionMs,
                    panelMode = TranscriptPanelMode.EXPANDED_SIDE_PANEL,
                    onClose = { transcriptState = transcriptState.copy(isOpen = false) },
                    onRetry = {},
                    onSelectTrack = { trackId ->
                        val nextCues = if (trackId == "en_1") enCues else heCues
                        transcriptState = transcriptState.copy(
                            selectedTrackId = trackId,
                            cues = nextCues,
                            matchingIndices = TranscriptParser.findMatchingCueIndices(nextCues, transcriptState.searchQuery),
                            activeMatchPosition = 0,
                        )
                    },
                    onSearchQueryChange = { q ->
                        transcriptState = transcriptState.copy(
                            searchQuery = q,
                            matchingIndices = TranscriptParser.findMatchingCueIndices(transcriptState.cues, q),
                            activeMatchPosition = 0,
                        )
                    },
                    onStepMatch = { delta ->
                        val matches = transcriptState.matchingIndices
                        if (matches.isNotEmpty()) {
                            val next = ((transcriptState.activeMatchPosition + delta) % matches.size + matches.size) % matches.size
                            transcriptState = transcriptState.copy(activeMatchPosition = next)
                            val targetMs = transcriptState.cues[matches[next]].startMs
                            seekTargets.add(targetMs)
                            currentPositionMs = targetMs
                        }
                    },
                    onCueClick = { _, cue ->
                        seekTargets.add(cue.startMs)
                        currentPositionMs = cue.startMs
                    },
                    onCopyCue = { cue -> copiedCues.add(cue) },
                    onSearchFocusChange = {},
                )
            }
        }

        // Speaker names are stripped and all 3 cues render with timestamps
        composeRule.waitUntilText("3 lines").assertIsDisplayed()
        composeRule.waitUntilText("08:14").assertIsDisplayed()

        // Search English "deadlock" -> 2 matches -> step Next jumps to 08:14 (494_000ms)
        composeRule.onNode(hasSetTextAction()).performTextReplacement("deadlock")
        composeRule.waitUntilText("1 / 2").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Next match").performClick()
        composeRule.waitUntilText("2 / 2").assertIsDisplayed()
        assertEquals(494_000L, seekTargets.last())

        // Search Hebrew with ASCII double quote -> matches תשפ״ז cue
        composeRule.onNode(hasSetTextAction()).performTextReplacement("""תשפ"ז""")
        composeRule.waitUntilText("1 / 1").assertIsDisplayed()

        // Copy quote at 08:14
        composeRule.onNodeWithContentDescription("Copy quote at 08:14").performClick()
        assertEquals(1, copiedCues.size)
        assertTrue(TranscriptParser.formatCopyText(copiedCues.first()).startsWith("[08:14]"))

        // Clear search and tap 15:00 cue -> seeks directly to 900_000ms
        composeRule.onNodeWithContentDescription("Clear transcript search").performClick()
        composeRule.waitUntilText("3 lines").assertIsDisplayed()
        composeRule.onNodeWithText("15:00").performClick()
        assertEquals(900_000L, seekTargets.last())

        // Switch language track HE -> EN
        composeRule.onNodeWithText("HE ▾").performClick()
        composeRule.waitUntilText("English").performClick()
        composeRule.waitUntilText("Welcome to the Deadlock lecture", substring = true).assertIsDisplayed()
    }
}
