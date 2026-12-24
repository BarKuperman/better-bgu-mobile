package com.betterbgu.app.feature.player

/** Inspect source cues before Media3 splits overlapping cues into display intervals. */
internal object SpeakerLabels {
    private const val TIME = """(?:\d+:)?\d{2}:\d{2}\.\d{3}"""
    private val timing = Regex("""$TIME[ \t]+-->[ \t]+$TIME(?:[ \t].*)?""")
    private val lineBreak = Regex("""\r\n?|\n""")
    private val tag = Regex("""<[^>]+>""")
    private const val WORD = """[a-zA-Zא-ת][a-zA-Zא-ת\u0591-\u05C7'’״׳.-]*"""
    private val prefix = Regex("""^[\p{Zs}\t\u200E\u200F]*($WORD(?:[ \t]+$WORD){0,3}):[\p{Zs}\t]+(?=\S)""")

    private data class Label(val start: Int, val end: Int, val name: String, val markup: String)

    fun filter(vtt: String): String {
        val labels = mutableListOf<Label>()
        val counts = mutableMapOf<String, Int>()
        var lineInBlock = 0
        var payloadNext = false
        var skip = true // WEBVTT header
        var start = 0
        for (line in lineBreak.splitToSequence(vtt)) {
            if (line.isEmpty()) {
                lineInBlock = 0
                skip = false
                payloadNext = false
            } else if (!skip) {
                when {
                    payloadNext -> {
                        labelAtStart(line, start)?.let {
                            labels.add(it)
                            counts[it.name] = counts.getOrDefault(it.name, 0) + 1
                        }
                        skip = true
                    }
                    lineInBlock == 0 && (line == "NOTE" || line.startsWith("NOTE ") ||
                        line.startsWith("NOTE\t") || line == "STYLE" || line == "REGION") -> skip = true
                    timing.matches(line) -> payloadNext = true
                    lineInBlock > 0 -> skip = true // Only one optional cue identifier.
                }
                lineInBlock++
            }
            start += line.length
            if (vtt.getOrNull(start) == '\r') start++
            if (vtt.getOrNull(start) == '\n') start++
        }
        if (counts.values.none { it >= 2 }) return vtt
        return buildString(vtt.length) {
            var cursor = 0
            for (label in labels) {
                if (counts.getValue(label.name) < 2) continue
                append(vtt, cursor, label.start)
                append(label.markup)
                cursor = label.end
            }
            append(vtt, cursor, vtt.length)
        }
    }

    private fun labelAtStart(line: String, start: Int): Label? {
        if (':' !in line) return null
        val visible = if ('<' in line) tag.replace(line, "") else line
        val match = prefix.find(visible) ?: return null
        // Retain voice and formatting tags, including tags inside the removed label.
        var end = match.value.length
        val markup = buildString {
            if ('<' in line) {
                for (span in tag.findAll(line)) {
                    if (span.range.first >= end) break
                    append(span.value)
                    end += span.value.length
                }
            }
        }
        return Label(start, start + end, match.groupValues[1], markup)
    }
}
