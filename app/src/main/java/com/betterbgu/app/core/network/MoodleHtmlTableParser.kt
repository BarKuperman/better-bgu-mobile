package com.betterbgu.app.core.network

import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * Pure-JVM HTML `<table>` parser for Moodle course pages, labels, assignments,
 * announcements, forums, and quizzes. Zero Android dependencies.
 */
internal object MoodleHtmlTableParser {

    private const val MAX_COL_SPAN = 12
    private const val MAX_ROW_SPAN = 20

    private val textAlignRegex = Regex("""text-align\s*:\s*([a-zA-Z-]+)""", RegexOption.IGNORE_CASE)
    private val cssDirectionRegex = Regex("""(?:^|;)\s*direction\s*:\s*(rtl|ltr)\b""", RegexOption.IGNORE_CASE)

    private val blockCellTags = setOf("p", "div", "li", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote")

    private data class DirectRow(
        val element: Element,
        val inThead: Boolean,
    )

    fun parseTable(table: Element, baseUrl: String): HtmlBlock.Table? {
        val directRows = collectDirectRows(table)
        if (directRows.isEmpty()) return null

        val gridRows = mutableListOf<MutableList<HtmlTableCell>>()
        val rowInThead = mutableListOf<Boolean>()
        val activeRowSpans = mutableListOf<Int>()

        var explicitLtrCellCount = 0
        var explicitRtlCellCount = 0

        for (directRow in directRows) {
            val cellElements = directRow.element.children().filter { child ->
                val tag = child.tagName().lowercase()
                tag == "th" || tag == "td"
            }
            if (cellElements.isEmpty()) continue

            val rowCells = mutableListOf<HtmlTableCell>()
            var col = 0

            fun advanceActiveRowSpans() {
                while (col < activeRowSpans.size && activeRowSpans[col] > 0) {
                    activeRowSpans[col] = activeRowSpans[col] - 1
                    rowCells.add(
                        HtmlTableCell(
                            spans = emptyList(),
                            colSpan = 1,
                            isHeader = directRow.inThead,
                            alignment = HtmlCellAlignment.START,
                        ),
                    )
                    col++
                }
            }

            for (cellEl in cellElements) {
                advanceActiveRowSpans()

                val cellDir = cellEl.attr("dir").trim().lowercase()
                when (cellDir) {
                    "ltr" -> explicitLtrCellCount++
                    "rtl" -> explicitRtlCellCount++
                }

                val colSpan = (cellEl.attr("colspan").trim().toIntOrNull() ?: 1).coerceIn(1, MAX_COL_SPAN)
                val rowSpan = (cellEl.attr("rowspan").trim().toIntOrNull() ?: 1).coerceIn(1, MAX_ROW_SPAN)
                val isHeaderCell = directRow.inThead || cellEl.tagName().equals("th", ignoreCase = true)
                val alignment = parseCellAlignment(cellEl)
                val spans = collectCellSpans(cellEl, baseUrl)

                rowCells.add(
                    HtmlTableCell(
                        spans = spans,
                        colSpan = colSpan,
                        isHeader = isHeaderCell,
                        alignment = alignment,
                    ),
                )

                while (activeRowSpans.size < col + colSpan) {
                    activeRowSpans.add(0)
                }
                if (rowSpan > 1) {
                    for (c in col until (col + colSpan)) {
                        activeRowSpans[c] = maxOf(activeRowSpans[c], rowSpan - 1)
                    }
                }
                col += colSpan
            }

            // Drain any remaining active rowspans to the right of the last explicit cell
            val lastActiveCol = activeRowSpans.indexOfLast { it > 0 }
            if (lastActiveCol >= col) {
                for (c in col..lastActiveCol) {
                    if (activeRowSpans[c] > 0) {
                        activeRowSpans[c] = activeRowSpans[c] - 1
                    }
                    rowCells.add(
                        HtmlTableCell(
                            spans = emptyList(),
                            colSpan = 1,
                            isHeader = directRow.inThead,
                            alignment = HtmlCellAlignment.START,
                        ),
                    )
                }
            }

            if (rowCells.any { it.spans.isNotEmpty() }) {
                gridRows.add(rowCells)
                rowInThead.add(directRow.inThead)
            }
        }

        if (gridRows.isEmpty()) return null

        // Pad short rows to uniform column span count
        val maxCols = gridRows.maxOfOrNull { row -> row.sumOf { it.colSpan } } ?: 0
        if (maxCols == 0) return null
        for (row in gridRows) {
            var currentCols = row.sumOf { it.colSpan }
            while (currentCols < maxCols) {
                row.add(HtmlTableCell(spans = emptyList()))
                currentCols++
            }
        }

        trimEmptyOuterColumns(gridRows)
        if (gridRows.isEmpty() || gridRows.all { it.isEmpty() }) return null

        val hasHeaderRow = detectHeaderRow(gridRows, rowInThead)
        val structuredRows = gridRows.mapIndexed { rowIdx, cells ->
            if (hasHeaderRow && rowIdx == 0) {
                cells.map { it.copy(isHeader = true) }
            } else {
                cells.toList()
            }
        }

        val isRtl = detectRtlTable(
            table = table,
            rows = structuredRows,
            explicitLtrCellCount = explicitLtrCellCount,
            explicitRtlCellCount = explicitRtlCellCount,
        )

        val compatRows = structuredRows.map { row ->
            buildList {
                for (cell in row) {
                    add(cell.spans)
                    repeat(cell.colSpan - 1) { add(emptyList()) }
                }
            }
        }

        return HtmlBlock.Table(
            rows = compatRows,
            hasHeaderRow = hasHeaderRow,
            structuredRows = structuredRows,
            isRtl = isRtl,
        )
    }

    private fun collectDirectRows(table: Element): List<DirectRow> {
        val theadRows = mutableListOf<DirectRow>()
        val bodyRows = mutableListOf<DirectRow>()
        val tfootRows = mutableListOf<DirectRow>()

        for (child in table.children()) {
            when (child.tagName().lowercase()) {
                "thead" -> {
                    child.children()
                        .filter { it.tagName().equals("tr", ignoreCase = true) }
                        .forEach { theadRows.add(DirectRow(it, inThead = true)) }
                }
                "tbody" -> {
                    child.children()
                        .filter { it.tagName().equals("tr", ignoreCase = true) }
                        .forEach { bodyRows.add(DirectRow(it, inThead = false)) }
                }
                "tfoot" -> {
                    child.children()
                        .filter { it.tagName().equals("tr", ignoreCase = true) }
                        .forEach { tfootRows.add(DirectRow(it, inThead = false)) }
                }
                "tr" -> {
                    bodyRows.add(DirectRow(child, inThead = false))
                }
            }
        }

        return buildList(theadRows.size + bodyRows.size + tfootRows.size) {
            addAll(theadRows)
            addAll(bodyRows)
            addAll(tfootRows)
        }
    }

    private fun parseCellAlignment(cell: Element): HtmlCellAlignment {
        val styleAttr = cell.attr("style")
        val styleAlign = textAlignRegex.find(styleAttr)?.groupValues?.getOrNull(1)?.trim()?.lowercase()
        val alignValue = styleAlign ?: cell.attr("align").trim().lowercase()
        return when (alignValue) {
            "center" -> HtmlCellAlignment.CENTER
            "left" -> HtmlCellAlignment.LEFT
            "right" -> HtmlCellAlignment.RIGHT
            "end" -> HtmlCellAlignment.END
            else -> HtmlCellAlignment.START
        }
    }

    private fun collectCellSpans(cell: Element, baseUrl: String): List<HtmlInlineSpan> {
        val rawSpans = mutableListOf<HtmlInlineSpan>()

        fun appendNewlineIfNeeded() {
            if (rawSpans.isEmpty()) return
            val lastText = spanText(rawSpans.last())
            if (!lastText.endsWith("\n")) {
                rawSpans.add(HtmlInlineSpan.Plain("\n"))
            }
        }

        fun walk(node: Node) {
            when (node) {
                is TextNode -> {
                    val cleaned = cleanInlineText(node.text())
                    if (cleaned.isNotEmpty()) {
                        rawSpans.addAll(MoodleAnnouncementParsers.splitTextWithAutoLinks(cleaned))
                    }
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    when {
                        tag == "br" -> rawSpans.add(HtmlInlineSpan.Plain("\n"))
                        tag == "img" -> Unit
                        tag == "table" -> {
                            // Flatten nested table text cleanly without polluting outer table rows
                            val nestedRows = collectDirectRows(node)
                            nestedRows.forEachIndexed { idx, nestedRow ->
                                if (idx > 0) appendNewlineIfNeeded()
                                val nestedCells = nestedRow.element.children().filter {
                                    val t = it.tagName().lowercase()
                                    t == "th" || t == "td"
                                }
                                nestedCells.forEachIndexed { cIdx, nestedCell ->
                                    if (cIdx > 0) rawSpans.add(HtmlInlineSpan.Plain(" | "))
                                    nestedCell.childNodes().forEach(::walk)
                                }
                            }
                            appendNewlineIfNeeded()
                        }
                        tag in blockCellTags -> {
                            appendNewlineIfNeeded()
                            if (tag == "li") {
                                rawSpans.add(HtmlInlineSpan.Plain("• "))
                            }
                            node.childNodes().forEach(::walk)
                            appendNewlineIfNeeded()
                        }
                        tag == "ul" || tag == "ol" -> {
                            appendNewlineIfNeeded()
                            node.childNodes().forEach(::walk)
                            appendNewlineIfNeeded()
                        }
                        tag == "a" -> {
                            val rawHref = node.attr("href").trim()
                            val href = if (
                                rawHref.startsWith("mailto:", ignoreCase = true) ||
                                rawHref.startsWith("tel:", ignoreCase = true)
                            ) {
                                rawHref
                            } else {
                                node.attr("abs:href").ifBlank { MoodleAnnouncementParsers.resolveUrl(baseUrl, rawHref) }
                            }
                            val label = cleanInlineText(node.text()).trim().ifBlank { href }
                            if (href.isNotBlank()) {
                                rawSpans.add(HtmlInlineSpan.Link(label, href))
                            } else if (label.isNotBlank()) {
                                rawSpans.addAll(MoodleAnnouncementParsers.splitTextWithAutoLinks(label))
                            }
                        }
                        tag == "strong" || tag == "b" -> {
                            if (node.selectFirst("a, br, p, div, li") != null) {
                                node.childNodes().forEach(::walk)
                            } else {
                                val t = cleanInlineText(node.text())
                                if (t.isNotEmpty()) rawSpans.add(HtmlInlineSpan.Bold(t))
                            }
                        }
                        tag == "em" || tag == "i" -> {
                            if (node.selectFirst("a, br, p, div, li") != null) {
                                node.childNodes().forEach(::walk)
                            } else {
                                val t = cleanInlineText(node.text())
                                if (t.isNotEmpty()) rawSpans.add(HtmlInlineSpan.Italic(t))
                            }
                        }
                        tag == "code" || tag == "pre" -> {
                            val t = node.text().replace('\u00A0', ' ')
                            if (t.isNotEmpty()) rawSpans.add(HtmlInlineSpan.Code(t))
                        }
                        else -> node.childNodes().forEach(::walk)
                    }
                }
            }
        }

        cell.childNodes().forEach(::walk)

        val normalized = trimCellSpans(MoodleAnnouncementParsers.normalizeSpans(rawSpans))
        if (normalized.isNotEmpty()) return normalized

        val fallback = cleanInlineText(cell.text()).trim()
        return if (fallback.isNotEmpty()) MoodleAnnouncementParsers.splitTextWithAutoLinks(fallback) else emptyList()
    }

    private fun cleanInlineText(raw: String): String {
        if (raw.isEmpty()) return ""
        return raw
            .replace('\u00A0', ' ')
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(Regex("""[ \t]+"""), " ")
    }

    private fun trimCellSpans(spans: List<HtmlInlineSpan>): List<HtmlInlineSpan> {
        if (spans.isEmpty()) return emptyList()
        val mutable = spans.toMutableList()

        // Collapse multiple consecutive newlines and spaces around newlines inside Plain spans
        for (i in mutable.indices) {
            val s = mutable[i]
            if (s is HtmlInlineSpan.Plain) {
                val collapsed = s.text
                    .replace(Regex("""[ \t]*\n[ \t]*"""), "\n")
                    .replace(Regex("""\n{3,}"""), "\n\n")
                mutable[i] = HtmlInlineSpan.Plain(collapsed)
            }
        }

        // Trim leading whitespace/newlines
        while (mutable.isNotEmpty()) {
            val trimmed = trimLeadingSpan(mutable.first())
            if (trimmed == null) {
                mutable.removeAt(0)
            } else {
                mutable[0] = trimmed
                break
            }
        }

        // Trim trailing whitespace/newlines
        while (mutable.isNotEmpty()) {
            val trimmed = trimTrailingSpan(mutable.last())
            if (trimmed == null) {
                mutable.removeAt(mutable.lastIndex)
            } else {
                mutable[mutable.lastIndex] = trimmed
                break
            }
        }

        return MoodleAnnouncementParsers.normalizeSpans(mutable)
    }

    private fun trimLeadingSpan(span: HtmlInlineSpan): HtmlInlineSpan? {
        val text = spanText(span)
        val trimmed = text.trimStart { it == ' ' || it == '\t' || it == '\n' || it == '\u00A0' }
        if (trimmed.isEmpty()) return null
        return replaceSpanText(span, trimmed)
    }

    private fun trimTrailingSpan(span: HtmlInlineSpan): HtmlInlineSpan? {
        val text = spanText(span)
        val trimmed = text.trimEnd { it == ' ' || it == '\t' || it == '\n' || it == '\u00A0' }
        if (trimmed.isEmpty()) return null
        return replaceSpanText(span, trimmed)
    }

    private fun replaceSpanText(span: HtmlInlineSpan, newText: String): HtmlInlineSpan = when (span) {
        is HtmlInlineSpan.Plain -> HtmlInlineSpan.Plain(newText)
        is HtmlInlineSpan.Bold -> HtmlInlineSpan.Bold(newText)
        is HtmlInlineSpan.Italic -> HtmlInlineSpan.Italic(newText)
        is HtmlInlineSpan.Code -> HtmlInlineSpan.Code(newText)
        is HtmlInlineSpan.Link -> span.copy(text = newText)
    }

    private fun trimEmptyOuterColumns(rows: MutableList<MutableList<HtmlTableCell>>) {
        // Trim leading spacer columns (only when every row has an empty unmerged cell at index 0)
        while (rows.all { it.size > 1 && it.first().colSpan == 1 && it.first().spans.isEmpty() }) {
            rows.forEach { it.removeAt(0) }
        }
        // Trim trailing spacer columns (only when every row has an empty unmerged cell at lastIndex)
        while (rows.all { it.size > 1 && it.last().colSpan == 1 && it.last().spans.isEmpty() }) {
            rows.forEach { it.removeAt(it.lastIndex) }
        }
    }

    private fun detectHeaderRow(
        rows: List<List<HtmlTableCell>>,
        rowInThead: List<Boolean>,
    ): Boolean {
        if (rows.isEmpty()) return false
        if (rowInThead.firstOrNull() == true) return true

        val firstRow = rows.first()
        val nonEmptyFirst = firstRow.filter { it.spans.isNotEmpty() }
        if (nonEmptyFirst.isEmpty()) return false
        if (nonEmptyFirst.all { it.isHeader }) return true

        // Fallback: bold-only first row followed by non-bold body rows
        if (rows.size >= 2 && nonEmptyFirst.size >= 2) {
            val firstAllBold = nonEmptyFirst.all { cell ->
                cell.spans.any { it is HtmlInlineSpan.Bold } &&
                    cell.spans.all { it is HtmlInlineSpan.Bold || (it is HtmlInlineSpan.Plain && it.text.isBlank()) }
            }
            if (firstAllBold) {
                val hasNonBoldBody = rows.drop(1).any { row ->
                    row.any { cell ->
                        cell.spans.any {
                            it !is HtmlInlineSpan.Bold && spanText(it).isNotBlank()
                        }
                    }
                }
                if (hasNonBoldBody) return true
            }
        }
        return false
    }

    private fun detectRtlTable(
        table: Element,
        rows: List<List<HtmlTableCell>>,
        explicitLtrCellCount: Int,
        explicitRtlCellCount: Int,
    ): Boolean {
        // 1. Explicit dir / CSS direction on <table> or an ancestor within the HTML fragment
        var cursor: Element? = table
        while (cursor != null) {
            val tag = cursor.tagName().lowercase()
            if (tag == "body" || tag == "html" || tag == "#root") break

            val dirAttr = cursor.attr("dir").trim().lowercase()
            if (dirAttr == "rtl") return true
            if (dirAttr == "ltr") return false

            val cssDir = cssDirectionRegex.find(cursor.attr("style"))?.groupValues?.getOrNull(1)?.lowercase()
            if (cssDir == "rtl") return true
            if (cssDir == "ltr") return false

            cursor = cursor.parent()
        }

        // 2. Hebrew character dominance across cell text
        var hebrewCount = 0
        var latinCount = 0
        for (row in rows) {
            for (cell in row) {
                for (span in cell.spans) {
                    for (ch in spanText(span)) {
                        when {
                            ch in '\u0590'..'\u05FF' -> hebrewCount++
                            ch in 'A'..'Z' || ch in 'a'..'z' -> latinCount++
                        }
                    }
                }
            }
        }
        if (hebrewCount > 0 && hebrewCount >= latinCount) {
            return true
        }

        // 3. BGU Moodle RTL TinyMCE signature: <table> has no dir attribute (inherits dir="rtl"
        //    from the Hebrew Moodle page), while TinyMCE stamps dir="ltr" on individual <th>/<td> cells.
        if (explicitLtrCellCount >= 2 && explicitRtlCellCount == 0) {
            return true
        }

        return false
    }

    internal fun spanText(span: HtmlInlineSpan): String = when (span) {
        is HtmlInlineSpan.Plain -> span.text
        is HtmlInlineSpan.Bold -> span.text
        is HtmlInlineSpan.Italic -> span.text
        is HtmlInlineSpan.Code -> span.text
        is HtmlInlineSpan.Link -> span.text
    }
}
