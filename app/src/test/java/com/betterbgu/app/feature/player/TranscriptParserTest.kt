package com.betterbgu.app.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptParserTest {

    @Test
    fun parseWebVtt_parsesHourAndMinuteTimestamps_skipsHeadersNotesStyles_andCleansMarkup() {
        val vtt = """
            WEBVTT

            NOTE This is a comment block
            spanning two lines

            STYLE
            ::cue { color: white; }

            1
            00:02:15.000 --> 00:02:20.500 align:start position:0%
            <v Dana><b>Hello</b> &amp; welcome to <i>Operating Systems</i>!

            08:14.250 --> 08:20.000
            שלום לכולם! נדבר על &quot;Deadlock&quot; היום.
        """.trimIndent()

        val cues = TranscriptParser.parseWebVtt(vtt, hideSpeakerNames = false, mergeMicroCues = false)

        assertEquals(2, cues.size)
        assertEquals(135_000L, cues[0].startMs)
        assertEquals(140_500L, cues[0].endMs)
        assertEquals("Hello & welcome to Operating Systems!", cues[0].text)

        assertEquals(494_250L, cues[1].startMs)
        assertEquals(500_000L, cues[1].endMs)
        assertEquals("""שלום לכולם! נדבר על "Deadlock" היום.""", cues[1].text)
    }

    @Test
    fun parseWebVtt_collapsesRollingDuplicates_andMergesShortMicroFragments() {
        val vtt = """
            WEBVTT

            00:00:10.000 --> 00:00:12.000
            Let us examine

            00:00:12.000 --> 00:00:14.000
            Let us examine

            00:00:14.300 --> 00:00:16.500
            the four Coffman conditions.

            00:00:17.000 --> 00:00:20.000
            First is Mutual Exclusion.
        """.trimIndent()

        val cues = TranscriptParser.parseWebVtt(vtt, mergeMicroCues = true)

        assertEquals(2, cues.size)
        assertEquals(10_000L, cues[0].startMs)
        assertEquals(16_500L, cues[0].endMs)
        assertEquals("Let us examine the four Coffman conditions.", cues[0].text)

        assertEquals(17_000L, cues[1].startMs)
        assertEquals("First is Mutual Exclusion.", cues[1].text)
    }

    @Test
    fun parseWebVtt_respectsHideSpeakerNamesUsingSpeakerLabelsFilter() {
        val vtt = """
            WEBVTT

            00:00:01.000 --> 00:00:05.000
            פרופ׳ דנה כהן: ברוכים הבאים לקורס מערכות הפעלה.

            00:00:06.000 --> 00:00:10.000
            פרופ׳ דנה כהן: היום נלמד על Deadlock וסמפורים.
        """.trimIndent()

        val withSpeakers = TranscriptParser.parseWebVtt(vtt, hideSpeakerNames = false, mergeMicroCues = false)
        val hiddenSpeakers = TranscriptParser.parseWebVtt(vtt, hideSpeakerNames = true, mergeMicroCues = false)

        assertTrue(withSpeakers[0].text.startsWith("פרופ׳ דנה כהן:"))
        assertFalse(hiddenSpeakers[0].text.contains("פרופ׳ דנה כהן:"))
        assertEquals("ברוכים הבאים לקורס מערכות הפעלה.", hiddenSpeakers[0].text)
        assertEquals("היום נלמד על Deadlock וסמפורים.", hiddenSpeakers[1].text)
    }

    @Test
    fun searchAndHighlightRanges_normalizesHebrewNiqqudAndQuotes() {
        val cues = listOf(
            TranscriptCue(1, 10_000L, 15_000L, "שָׁלוֹם לְכוּלָּם בסמסטר תשפ״ז על Deadlock."),
            TranscriptCue(2, 20_000L, 25_000L, "נשתמש ב-Mutex ו-Semaphore."),
            TranscriptCue(3, 30_000L, 35_000L, "DEADLOCK detection via Banker’s Algorithm."),
        )

        // Search with plain Hebrew + ASCII double quote matches niqqud & Hebrew gershayim
        assertEquals(listOf(0), TranscriptParser.findMatchingCueIndices(cues, """שלום לכולם בסמסטר תשפ"ז"""))
        // Case-insensitive English match across cues
        assertEquals(listOf(0, 2), TranscriptParser.findMatchingCueIndices(cues, "deadlock"))
        // ASCII apostrophe matches curly apostrophe
        assertEquals(listOf(2), TranscriptParser.findMatchingCueIndices(cues, "banker's"))

        // Verify highlight range maps back cleanly onto original string with niqqud
        val ranges = TranscriptParser.findHighlightRanges(cues[0].text, """תשפ"ז""")
        assertEquals(1, ranges.size)
        assertEquals("תשפ״ז", cues[0].text.substring(ranges[0]))

        val niqqudRanges = TranscriptParser.findHighlightRanges(cues[0].text, "שלום")
        assertEquals(1, niqqudRanges.size)
        assertEquals("שָׁלוֹם", cues[0].text.substring(niqqudRanges[0]))
    }

    @Test
    fun activeCueIndex_andFormatCopyText_handleBoundaries() {
        val cues = listOf(
            TranscriptCue(1, 10_000L, 20_000L, "First line"),
            TranscriptCue(2, 25_000L, 35_000L, "Second line"),
            TranscriptCue(3, 3_665_000L, 3_670_000L, "Over one hour"),
        )

        assertEquals(-1, TranscriptParser.activeCueIndex(emptyList(), 10_000L))
        assertEquals(-1, TranscriptParser.activeCueIndex(cues, 5_000L))
        assertEquals(0, TranscriptParser.activeCueIndex(cues, 10_000L))
        assertEquals(0, TranscriptParser.activeCueIndex(cues, 24_999L))
        assertEquals(1, TranscriptParser.activeCueIndex(cues, 25_000L))
        assertEquals(2, TranscriptParser.activeCueIndex(cues, 4_000_000L))

        assertEquals("[00:10] First line", TranscriptParser.formatCopyText(cues[0]))
        assertEquals("[1:01:05] Over one hour", TranscriptParser.formatCopyText(cues[2]))
    }
}
