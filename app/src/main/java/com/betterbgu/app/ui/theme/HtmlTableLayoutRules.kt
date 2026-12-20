package com.betterbgu.app.ui.theme

import com.betterbgu.app.core.network.HtmlBlock
import com.betterbgu.app.core.network.HtmlInlineSpan
import com.betterbgu.app.core.network.HtmlTableCell

data class ComputedTableLayout(
    val columnWidthsDp: List<Float>,
    val totalWidthDp: Float,
    val needsHorizontalScroll: Boolean,
)

/**
 * Pure-JVM column width sizing rules for [HtmlBlock.Table].
 *
 * Ignores broken WYSIWYG inline percentages/pixel widths and derives shared per-column
 * widths from cell content so all rows align vertically, compact columns stay compact,
 * narrow tables expand cleanly to fill available width, and wide tables scroll smoothly.
 * Zero Android dependencies.
 */
object HtmlTableLayoutRules {

    private const val MIN_COLUMN_WIDTH_DP = 52f
    private const val MAX_COLUMN_WIDTH_MULTI_DP = 200f
    private const val MAX_COLUMN_WIDTH_NARROW_TABLE_DP = 240f
    private const val CELL_HORIZONTAL_CHROME_DP = 20f
    private const val GENTLE_FIT_OVERFLOW_RATIO = 1.25f

    fun resolveStructuredRows(table: HtmlBlock.Table): List<List<HtmlTableCell>> {
        if (table.structuredRows.isNotEmpty()) return table.structuredRows
        return table.rows.mapIndexed { rowIdx, row ->
            val isHeader = table.hasHeaderRow && rowIdx == 0
            row.map { cellSpans ->
                HtmlTableCell(
                    spans = cellSpans,
                    colSpan = 1,
                    isHeader = isHeader,
                )
            }
        }
    }

    fun computeLayout(
        table: HtmlBlock.Table,
        availableWidthDp: Float,
    ): ComputedTableLayout {
        val rows = resolveStructuredRows(table)
        val columnCount = rows.maxOfOrNull { row -> row.sumOf { it.colSpan } } ?: 0
        if (columnCount <= 0) {
            return ComputedTableLayout(
                columnWidthsDp = emptyList(),
                totalWidthDp = 0f,
                needsHorizontalScroll = false,
            )
        }

        val safeAvailable = availableWidthDp.coerceAtLeast(160f)
        val maxColDp = if (columnCount <= 2) MAX_COLUMN_WIDTH_NARROW_TABLE_DP else MAX_COLUMN_WIDTH_MULTI_DP

        val naturalWidths = FloatArray(columnCount) { MIN_COLUMN_WIDTH_DP }
        val minReadableWidths = FloatArray(columnCount) { MIN_COLUMN_WIDTH_DP }

        // Pass 1: measure unmerged (colSpan == 1) cells directly into their columns
        for (row in rows) {
            var col = 0
            for (cell in row) {
                val span = cell.colSpan.coerceAtLeast(1)
                if (span == 1 && col < columnCount) {
                    val metrics = measureCellWidths(cell, maxColDp)
                    if (metrics.preferredDp > naturalWidths[col]) {
                        naturalWidths[col] = metrics.preferredDp
                    }
                    if (metrics.minReadableDp > minReadableWidths[col]) {
                        minReadableWidths[col] = metrics.minReadableDp
                    }
                }
                col += span
            }
        }

        // Pass 2: ensure merged (colSpan > 1) cells have enough combined width across spanned columns
        for (row in rows) {
            var col = 0
            for (cell in row) {
                val span = cell.colSpan.coerceAtLeast(1)
                if (span > 1 && col < columnCount) {
                    val endCol = (col + span).coerceAtMost(columnCount)
                    val spanCols = endCol - col
                    if (spanCols > 0) {
                        val metrics = measureCellWidths(cell, maxColDp * spanCols)
                        var currentNaturalSum = 0f
                        for (c in col until endCol) currentNaturalSum += naturalWidths[c]
                        if (metrics.preferredDp > currentNaturalSum) {
                            val extraEach = (metrics.preferredDp - currentNaturalSum) / spanCols
                            for (c in col until endCol) {
                                naturalWidths[c] = (naturalWidths[c] + extraEach).coerceAtMost(maxColDp)
                            }
                        }
                    }
                }
                col += span
            }
        }

        // Ensure minReadable never exceeds natural
        for (c in 0 until columnCount) {
            if (minReadableWidths[c] > naturalWidths[c]) {
                minReadableWidths[c] = naturalWidths[c]
            }
        }

        val naturalSum = naturalWidths.sum()
        val minReadableSum = minReadableWidths.sum()

        val finalWidths: List<Float>
        val needsScroll: Boolean

        when {
            // Fits comfortably within available width: expand proportionally to fill the card
            naturalSum <= safeAvailable -> {
                val scale = safeAvailable / naturalSum
                finalWidths = naturalWidths.map { it * scale }
                needsScroll = false
            }

            // Slightly wider than available width, but fits without breaking any word mid-word:
            // gently compress only the slack above minReadableWidth so the user doesn't have to scroll
            naturalSum <= safeAvailable * GENTLE_FIT_OVERFLOW_RATIO && minReadableSum <= safeAvailable -> {
                val totalSlack = (naturalSum - minReadableSum).coerceAtLeast(1f)
                val targetSlack = (safeAvailable - minReadableSum).coerceAtLeast(0f)
                val slackRatio = (targetSlack / totalSlack).coerceIn(0f, 1f)
                finalWidths = List(columnCount) { c ->
                    minReadableWidths[c] + (naturalWidths[c] - minReadableWidths[c]) * slackRatio
                }
                needsScroll = false
            }

            // Genuinely wide table: preserve comfortable natural widths and enable smooth horizontal scroll
            else -> {
                finalWidths = naturalWidths.toList()
                needsScroll = true
            }
        }

        return ComputedTableLayout(
            columnWidthsDp = finalWidths,
            totalWidthDp = finalWidths.sum(),
            needsHorizontalScroll = needsScroll,
        )
    }

    fun spanWidthDp(
        columnWidthsDp: List<Float>,
        startCol: Int,
        colSpan: Int,
    ): Float {
        if (columnWidthsDp.isEmpty() || startCol >= columnWidthsDp.size) return MIN_COLUMN_WIDTH_DP
        val endCol = (startCol + colSpan.coerceAtLeast(1)).coerceAtMost(columnWidthsDp.size)
        var sum = 0f
        for (c in startCol until endCol) {
            sum += columnWidthsDp[c]
        }
        return sum
    }

    private data class CellWidthMetrics(
        val preferredDp: Float,
        val minReadableDp: Float,
    )

    private fun measureCellWidths(cell: HtmlTableCell, maxColDp: Float): CellWidthMetrics {
        if (cell.spans.isEmpty()) {
            return CellWidthMetrics(preferredDp = MIN_COLUMN_WIDTH_DP, minReadableDp = MIN_COLUMN_WIDTH_DP)
        }

        val fullText = buildString {
            for (span in cell.spans) {
                append(
                    when (span) {
                        is HtmlInlineSpan.Plain -> span.text
                        is HtmlInlineSpan.Bold -> span.text
                        is HtmlInlineSpan.Italic -> span.text
                        is HtmlInlineSpan.Code -> span.text
                        is HtmlInlineSpan.Link -> span.text
                    },
                )
            }
        }.trim()

        if (fullText.isEmpty()) {
            return CellWidthMetrics(preferredDp = MIN_COLUMN_WIDTH_DP, minReadableDp = MIN_COLUMN_WIDTH_DP)
        }

        val lines = fullText.split('\n')
        var longestLineDp = 0f
        var longestWordDp = 0f

        for (line in lines) {
            val trimmedLine = line.trim()
            if (trimmedLine.isEmpty()) continue
            val lineDp = estimateTextWidthDp(trimmedLine, isHeader = cell.isHeader)
            if (lineDp > longestLineDp) longestLineDp = lineDp

            for (word in trimmedLine.split(Regex("""\s+"""))) {
                if (word.isEmpty()) continue
                val wordDp = estimateTextWidthDp(word, isHeader = cell.isHeader)
                if (wordDp > longestWordDp) longestWordDp = wordDp
            }
        }

        val preferred = (longestLineDp + CELL_HORIZONTAL_CHROME_DP).coerceIn(MIN_COLUMN_WIDTH_DP, maxColDp)
        val minReadableCap = (maxColDp * 0.72f).coerceAtLeast(MIN_COLUMN_WIDTH_DP)
        val minReadable = (longestWordDp + CELL_HORIZONTAL_CHROME_DP)
            .coerceIn(MIN_COLUMN_WIDTH_DP, minReadableCap)
            .coerceAtMost(preferred)

        return CellWidthMetrics(preferredDp = preferred, minReadableDp = minReadable)
    }

    private fun estimateTextWidthDp(text: String, isHeader: Boolean): Float {
        val scale = if (isHeader) 1.06f else 1.0f
        var width = 0f
        for (ch in text) {
            width += when {
                ch == ' ' -> 3.6f
                ch in '0'..'9' -> 6.8f
                ch in ".,:;!|/'\"-()[]" -> 4.2f
                ch == '%' -> 8.2f
                ch in 'A'..'Z' -> 8.2f
                ch in '\u0590'..'\u05FF' -> 7.4f
                else -> 6.8f
            }
        }
        return width * scale
    }
}
