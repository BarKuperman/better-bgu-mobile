package com.betterbgu.app.core.update

import com.betterbgu.app.core.network.HtmlBlock
import com.betterbgu.app.core.network.HtmlInlineSpan
import com.betterbgu.app.core.security.ExternalUrlKind
import com.betterbgu.app.core.security.ExternalUrlPolicy

/** Deliberately small Markdown subset. Leave raw HTML, images and unsupported syntax as text. */
internal object ReleaseNotes {
    private val heading = Regex("""^(#{1,6})\s+(.+)$""")
    private val bullet = Regex("""^[-*+]\s+(.+)$""")
    private val token = Regex("""\*\*([^*]+)\*\*|__([^_]+)__|`([^`]+)`|(?<!!)\[([^\]]+)]\((https?://[^\s)]+)\)""")

    fun blocks(notes: String): List<HtmlBlock> = notes.lineSequence().map(String::trim)
        .filter(String::isNotEmpty).map { line ->
            val title = heading.matchEntire(line)
            val item = bullet.matchEntire(line)
            when {
                title != null -> HtmlBlock.Heading(title.groupValues[1].length, spans(title.groupValues[2]))
                item != null -> HtmlBlock.BulletItem("•", spans(item.groupValues[1]))
                else -> HtmlBlock.Paragraph(spans(line))
            }
        }.toList()

    private fun spans(line: String) = buildList {
        var cursor = 0
        for (match in token.findAll(line)) {
            if (cursor < match.range.first) add(HtmlInlineSpan.Plain(line.substring(cursor, match.range.first)))
            val (bold, alternate, code, label, href) = match.destructured
            add(when {
                code.isNotEmpty() -> HtmlInlineSpan.Code(code)
                label.isEmpty() -> HtmlInlineSpan.Bold(bold.ifEmpty { alternate })
                ExternalUrlPolicy.sanitizeAllowedUrl(href, ExternalUrlKind.WEB_ONLY) != null ->
                    HtmlInlineSpan.Link(label, href)
                else -> HtmlInlineSpan.Plain(match.value)
            })
            cursor = match.range.last + 1
        }
        if (cursor < line.length) add(HtmlInlineSpan.Plain(line.substring(cursor)))
    }
}
