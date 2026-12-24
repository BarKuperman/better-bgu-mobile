package com.betterbgu.app.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SpeakerLabelsTest {
    private fun track(vararg cues: String) = cues.mapIndexed { i, text ->
        "id-$i\n00:00:0$i.000 --> 00:00:09.000 align:start\n$text"
    }.joinToString("\n\n", prefix = "WEBVTT\n\n")

    @Test fun removesRepeatedNamesIncludingFirstOccurrence() {
        for (name in listOf("Dana", "יוסי כהן", "Mary Ann Smith", "Dr. Jean-Luc O’Neil Jr.")) {
            assertEquals(
                track("Hello: again", "שלום", "Guest: hi"),
                SpeakerLabels.filter(track("$name: Hello: again", "$name: שלום", "Guest: hi")),
            )
        }
    }

    @Test fun onlyCueStartsCountEvenWithOverlappingTimes() {
        val input = track("Dana: Hello\nDana: again", "Reply from Dana: hi\nDana: hello")
        assertSame(input, SpeakerLabels.filter(input))
    }

    @Test fun preservesLaterLinesAndFurtherPrefixes() {
        assertEquals(
            track("Dana: hi\nDana: again", "10:30"),
            SpeakerLabels.filter(track("Dana: Dana: hi\nDana: again", "Dana: 10:30")),
        )
    }

    @Test fun skipsNonLabelsAndUnrepeatedNames() {
        for (text in listOf("10:30", "https://example.org", "A B C D E: hello", "Dana:hi", "Dana:", "2026: test")) {
            val input = track(text, text, "Guest: hi")
            assertSame(input, SpeakerLabels.filter(input))
        }
    }

    @Test fun skipsMetadataAndComments() {
        val input = "WEBVTT\n\nNOTE test\n00:00.000 --> 00:01.000\nDana: note\n\n" +
            "00:01.000 --> 00:02.000\nDana: only once"
        assertSame(input, SpeakerLabels.filter(input))
    }

    @Test fun preservesMarkupAndWindowsLineEndings() {
        val input = "\uFEFFWEBVTT\r\n\r\n00:00.000 --> 00:01.000\r\n<v A><b>Dana:</b> Hello\r\n\r\n" +
            "00:01.000 --> 00:02.000\r\nDana: <i>text</i>"
        assertEquals(input.replace("Dana:</b> ", "</b>").replace("Dana: ", ""), SpeakerLabels.filter(input))
    }

    @Test fun repeatedTechnicalLabelsFollowSameRule() {
        assertEquals(track("one", "two"), SpeakerLabels.filter(track("TCP: one", "TCP: two")))
    }
}
