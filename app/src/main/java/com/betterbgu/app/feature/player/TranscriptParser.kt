package com.betterbgu.app.feature.player

import java.util.Locale

data class TranscriptCue(
    val id: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * Pure-JVM WebVTT transcript parser, micro-cue grouper, and Hebrew/English search matcher.
 *
 * Designed for BGU Moodle `subs.php` and offline `.vtt` caption tracks:
 * - Reuses [SpeakerLabels.filter] when the user has enabled "Hide speaker names".
 * - Strips inline VTT tags (`<c>`, `<v>`, `<b>`, timestamps) and decodes common HTML entities.
 * - Deduplicates identical adjacent lines and merges choppy micro-fragments while preserving exact
 *   cue start timestamps for dual-stream seeking.
 * - Normalizes Hebrew niqqud and quote variants (`״`/`”`/`"` and `׳`/`’`/`'`) so search queries
 *   match reliably across BGU auto-captions and map highlight ranges back to the original text.
 */
object TranscriptParser {

    private val lineBreak = Regex("""\r\n?|\n""")
    private val timingLine = Regex(
        """^\s*((?:\d+:)?\d{2}:\d{2}\.\d{3})\s+-->\s+((?:\d+:)?\d{2}:\d{2}\.\d{3})(?:\s.*)?$""",
    )
    private val vttTag = Regex("""<[^>]+>""")
    private val multiSpace = Regex("""[\p{Zs}\t]+""")
    private val sentenceEnding = Regex("""[.?!…׃]["'”’)\]]*$""")

    private const val MERGE_MIN_LENGTH = 44
    private const val MERGE_MAX_COMBINED_LENGTH = 180
    private const val MERGE_MAX_GAP_MS = 1_200L

    fun parseWebVtt(
        rawVtt: String,
        hideSpeakerNames: Boolean = false,
        mergeMicroCues: Boolean = true,
    ): List<TranscriptCue> {
        if (rawVtt.isBlank()) return emptyList()
        val cleanedInput = rawVtt.removePrefix("\uFEFF")
        val filtered = if (hideSpeakerNames) SpeakerLabels.filter(cleanedInput) else cleanedInput

        val rawCues = mutableListOf<TranscriptCue>()
        val lines = lineBreak.split(filtered)
        var i = 0
        var nextId = 1

        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty() || line.startsWith("WEBVTT")) {
                i++
                continue
            }
            if (line == "NOTE" || line.startsWith("NOTE ") || line.startsWith("NOTE\t") ||
                line == "STYLE" || line == "REGION"
            ) {
                i++
                while (i < lines.size && lines[i].isNotBlank()) i++
                continue
            }

            // Optional cue identifier line followed by timing line
            val match = timingLine.matchEntire(line)
                ?: lines.getOrNull(i + 1)?.let { next ->
                    timingLine.matchEntire(next.trim())?.also { i++ }
                }

            if (match == null) {
                i++
                continue
            }

            val startMs = parseTimestampMs(match.groupValues[1])
            val endMs = parseTimestampMs(match.groupValues[2]).coerceAtLeast(startMs)
            i++

            val payloadLines = mutableListOf<String>()
            while (i < lines.size && lines[i].isNotBlank()) {
                payloadLines.add(lines[i])
                i++
            }

            val text = cleanCueText(payloadLines)
            if (text.isNotEmpty()) {
                val prev = rawCues.lastOrNull()
                if (prev != null && prev.text == text && startMs <= prev.endMs + 250L) {
                    // Collapse identical rolling-caption duplicate into one cue spanning both intervals
                    rawCues[rawCues.lastIndex] = prev.copy(endMs = maxOf(prev.endMs, endMs))
                } else {
                    rawCues.add(TranscriptCue(id = nextId++, startMs = startMs, endMs = endMs, text = text))
                }
            }
        }

        if (!mergeMicroCues || rawCues.size <= 1) return rawCues

        val merged = mutableListOf<TranscriptCue>()
        var mergedId = 1
        for (cue in rawCues) {
            val prev = merged.lastOrNull()
            val gapMs = if (prev != null) cue.startMs - prev.endMs else Long.MAX_VALUE
            val canMerge = prev != null &&
                gapMs in -250L..MERGE_MAX_GAP_MS &&
                prev.text.length < MERGE_MIN_LENGTH &&
                !sentenceEnding.containsMatchIn(prev.text) &&
                !startsWithDifferentSpeaker(prev.text, cue.text) &&
                (prev.text.length + 1 + cue.text.length) <= MERGE_MAX_COMBINED_LENGTH

            if (canMerge) {
                merged[merged.lastIndex] = prev!!.copy(
                    endMs = maxOf(prev.endMs, cue.endMs),
                    text = "${prev.text} ${cue.text}",
                )
            } else {
                merged.add(cue.copy(id = mergedId++))
            }
        }
        return merged
    }

    internal fun parseTimestampMs(timestamp: String): Long {
        val parts = timestamp.trim().split(':')
        val (hours, minutes, secPart) = when (parts.size) {
            3 -> Triple(parts[0].toLongOrNull() ?: 0L, parts[1].toLongOrNull() ?: 0L, parts[2])
            2 -> Triple(0L, parts[0].toLongOrNull() ?: 0L, parts[1])
            else -> return 0L
        }
        val secPieces = secPart.split('.')
        val seconds = secPieces.getOrNull(0)?.toLongOrNull() ?: 0L
        val millis = secPieces.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
        return ((hours * 3600L + minutes * 60L + seconds) * 1000L) + millis
    }

    /**
     * Normalizes text for Hebrew/English transcript search:
     * strips niqqud (`\u0591`..`\u05C7`), normalizes quote variants, collapses whitespace, lowercases.
     */
    fun normalizeForSearch(input: String): String {
        return buildNormalizedWithMap(input).normalized
    }

    fun findMatchingCueIndices(cues: List<TranscriptCue>, query: String): List<Int> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return emptyList()
        val matches = ArrayList<Int>()
        for (index in cues.indices) {
            if (normalizeForSearch(cues[index].text).contains(normQuery)) {
                matches.add(index)
            }
        }
        return matches
    }

    /**
     * Finds all non-overlapping inclusive [IntRange] match spans in [text]
     * corresponding to normalized occurrences of [query].
     */
    fun findHighlightRanges(text: String, query: String): List<IntRange> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty() || text.isEmpty()) return emptyList()

        val mapped = buildNormalizedWithMap(text)
        if (mapped.normalized.isEmpty()) return emptyList()

        val ranges = mutableListOf<IntRange>()
        var searchFrom = 0
        while (searchFrom <= mapped.normalized.length - normQuery.length) {
            val found = mapped.normalized.indexOf(normQuery, startIndex = searchFrom)
            if (found < 0) break
            val origStart = mapped.origStartIndices[found]
            val origEnd = mapped.origEndIndices[found + normQuery.length - 1]
            ranges.add(origStart..origEnd)
            searchFrom = found + normQuery.length
        }
        return ranges
    }

    /**
     * Returns the index of the cue active at [positionMs], or `-1` if [cues] is empty or
     * [positionMs] precedes the first cue.
     */
    fun activeCueIndex(cues: List<TranscriptCue>, positionMs: Long): Int {
        if (cues.isEmpty()) return -1
        if (positionMs < cues.first().startMs) return -1
        var low = 0
        var high = cues.lastIndex
        var best = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startMs <= positionMs) {
                best = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return best
    }

    fun formatTimestampMs(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatCopyText(cue: TranscriptCue): String =
        "[${formatTimestampMs(cue.startMs)}] ${cue.text}"

    private fun cleanCueText(lines: List<String>): String {
        val joined = lines.joinToString(" ") { raw ->
            decodeHtmlEntities(vttTag.replace(raw, ""))
                .replace('\u200E', ' ')
                .replace('\u200F', ' ')
                .trim()
        }
        return multiSpace.replace(joined, " ").trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        if ('&' !in input) return input
        return input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lrm;", "")
            .replace("&rlm;", "")
    }

    private fun startsWithDifferentSpeaker(prevText: String, nextText: String): Boolean {
        val nextSpeaker = extractSpeakerPrefix(nextText) ?: return false
        val prevSpeaker = extractSpeakerPrefix(prevText)
        return prevSpeaker != null && prevSpeaker != nextSpeaker
    }

    private fun extractSpeakerPrefix(text: String): String? {
        val colon = text.indexOf(':')
        if (colon !in 1..32) return null
        val candidate = text.substring(0, colon).trim()
        if (candidate.isEmpty() || candidate.count { it == ' ' } > 3) return null
        return candidate
    }

    private class NormalizedTextMap(
        val normalized: String,
        val origStartIndices: IntArray,
        val origEndIndices: IntArray,
    )

    private fun buildNormalizedWithMap(input: String): NormalizedTextMap {
        val sb = StringBuilder(input.length)
        val starts = ArrayList<Int>(input.length)
        val ends = ArrayList<Int>(input.length)
        var lastWasSpace = true // trim leading whitespace

        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                // Skip Hebrew niqqud / cantillation marks and bidi control chars; extend previous char's end span
                ch in '\u0591'..'\u05C7' || ch == '\u200E' || ch == '\u200F' -> {
                    if (ends.isNotEmpty() && !lastWasSpace) {
                        ends[ends.lastIndex] = i
                    }
                }
                ch.isWhitespace() -> {
                    if (!lastWasSpace) {
                        sb.append(' ')
                        starts.add(i)
                        ends.add(i)
                        lastWasSpace = true
                    } else if (ends.isNotEmpty()) {
                        ends[ends.lastIndex] = i
                    }
                }
                else -> {
                    val normalizedChar = when (ch) {
                        '״', '”', '“', '„' -> '"'
                        '׳', '’', '‘', '‛' -> '\''
                        else -> ch.lowercaseChar()
                    }
                    sb.append(normalizedChar)
                    starts.add(i)
                    ends.add(i)
                    lastWasSpace = false
                }
            }
            i++
        }

        // Trim trailing space if present
        if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
            sb.setLength(sb.length - 1)
            starts.removeAt(starts.lastIndex)
            ends.removeAt(ends.lastIndex)
        }

        return NormalizedTextMap(
            normalized = sb.toString(),
            origStartIndices = starts.toIntArray(),
            origEndIndices = ends.toIntArray(),
        )
    }
}
