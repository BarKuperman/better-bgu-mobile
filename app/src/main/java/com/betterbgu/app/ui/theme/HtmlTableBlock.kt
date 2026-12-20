package com.betterbgu.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.network.HtmlBlock
import com.betterbgu.app.core.network.HtmlCellAlignment
import com.betterbgu.app.feature.announcements.RichSpansText

/**
 * Shared Material 3 renderer for [HtmlBlock.Table] across Course Pages, Announcements,
 * Forums, Assignments, and Quizzes.
 *
 * Uses [HtmlTableLayoutRules] to compute shared per-column widths from cell content,
 * honors RTL table direction, aligns columns vertically across rows, and provides smooth
 * in-place horizontal scrolling with edge fades and a thin bottom scroll indicator for wide tables.
 */
@Composable
internal fun HtmlTableBlock(
    table: HtmlBlock.Table,
    onLinkClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rows = remember(table) { HtmlTableLayoutRules.resolveStructuredRows(table) }
    if (rows.isEmpty()) return

    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val headerBg = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
    val stripedRowBg = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.45f)
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    val rowDividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val colDividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
    val headerTextStyle = MaterialTheme.typography.labelMedium.copy(
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
    val bodyTextStyle = MaterialTheme.typography.bodySmall.copy(
        color = MaterialTheme.colorScheme.onSurface,
    )
    val scrollTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
    val scrollThumbColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)

    val tableLayoutDirection = if (table.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // Account for 1.dp border on start & end of the Surface
        val availableWidthDp = (maxWidth.value - 2f).coerceAtLeast(160f)
        val layout = remember(table, availableWidthDp) {
            HtmlTableLayoutRules.computeLayout(table, availableWidthDp)
        }
        if (layout.columnWidthsDp.isEmpty()) return@BoxWithConstraints

        val scrollState = rememberScrollState()

        CompositionLocalProvider(LocalLayoutDirection provides tableLayoutDirection) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = surfaceColor,
                border = BorderStroke(1.dp, borderColor),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(scrollState),
                        ) {
                            Column(modifier = Modifier.width(layout.totalWidthDp.dp)) {
                                rows.forEachIndexed { rowIdx, cells ->
                                    val isHeaderRow = table.hasHeaderRow && rowIdx == 0
                                    if (rowIdx > 0) {
                                        HorizontalDivider(
                                            thickness = if (isHeaderRow || (table.hasHeaderRow && rowIdx == 1)) 1.dp else 0.5.dp,
                                            color = rowDividerColor,
                                        )
                                    }

                                    val bodyIndex = if (table.hasHeaderRow) rowIdx - 1 else rowIdx
                                    val rowBackground = when {
                                        isHeaderRow -> headerBg
                                        bodyIndex % 2 == 1 -> stripedRowBg
                                        else -> Color.Transparent
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(IntrinsicSize.Min)
                                            .background(rowBackground),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        var colIndex = 0
                                        for (cell in cells) {
                                            val cellWidthDp = HtmlTableLayoutRules.spanWidthDp(
                                                columnWidthsDp = layout.columnWidthsDp,
                                                startCol = colIndex,
                                                colSpan = cell.colSpan,
                                            )
                                            val drawStartHairline = colIndex > 0
                                            val isCellHeader = isHeaderRow || cell.isHeader
                                            val cellTextAlign = when (cell.alignment) {
                                                HtmlCellAlignment.CENTER -> TextAlign.Center
                                                HtmlCellAlignment.LEFT -> TextAlign.Left
                                                HtmlCellAlignment.RIGHT -> TextAlign.Right
                                                HtmlCellAlignment.END -> TextAlign.End
                                                HtmlCellAlignment.START -> TextAlign.Unspecified
                                            }
                                            val cellContentAlignment = when (cell.alignment) {
                                                HtmlCellAlignment.CENTER -> Alignment.Center
                                                HtmlCellAlignment.END -> Alignment.CenterEnd
                                                HtmlCellAlignment.LEFT -> if (table.isRtl) Alignment.CenterEnd else Alignment.CenterStart
                                                HtmlCellAlignment.RIGHT -> if (table.isRtl) Alignment.CenterStart else Alignment.CenterEnd
                                                HtmlCellAlignment.START -> Alignment.CenterStart
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .width(cellWidthDp.dp)
                                                    .fillMaxHeight()
                                                    .drawBehind {
                                                        if (drawStartHairline) {
                                                            val x = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                                                            drawLine(
                                                                color = colDividerColor,
                                                                start = Offset(x, 0f),
                                                                end = Offset(x, size.height),
                                                                strokeWidth = 0.5.dp.toPx(),
                                                            )
                                                        }
                                                    }
                                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                                contentAlignment = cellContentAlignment,
                                            ) {
                                                if (cell.spans.isNotEmpty()) {
                                                    RichSpansText(
                                                        spans = cell.spans,
                                                        style = if (isCellHeader) headerTextStyle else bodyTextStyle,
                                                        onLinkClick = onLinkClick,
                                                        textAlign = cellTextAlign,
                                                    )
                                                }
                                            }

                                            colIndex += cell.colSpan.coerceAtLeast(1)
                                        }
                                    }
                                }
                            }
                        }

                        // Subtle edge fade overlays when the table can scroll horizontally
                        if (scrollState.maxValue > 0) {
                            val showPhysicalLeftFade = if (table.isRtl) scrollState.canScrollForward else scrollState.canScrollBackward
                            val showPhysicalRightFade = if (table.isRtl) scrollState.canScrollBackward else scrollState.canScrollForward
                            if (showPhysicalLeftFade || showPhysicalRightFade) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .drawBehind {
                                            val fadeWidthPx = 18.dp.toPx().coerceAtMost(size.width / 3f)
                                            if (showPhysicalLeftFade) {
                                                drawRect(
                                                    brush = Brush.horizontalGradient(
                                                        colors = listOf(surfaceColor.copy(alpha = 0.92f), Color.Transparent),
                                                        startX = 0f,
                                                        endX = fadeWidthPx,
                                                    ),
                                                    topLeft = Offset.Zero,
                                                    size = androidx.compose.ui.geometry.Size(fadeWidthPx, size.height),
                                                )
                                            }
                                            if (showPhysicalRightFade) {
                                                val startX = size.width - fadeWidthPx
                                                drawRect(
                                                    brush = Brush.horizontalGradient(
                                                        colors = listOf(Color.Transparent, surfaceColor.copy(alpha = 0.92f)),
                                                        startX = startX,
                                                        endX = size.width,
                                                    ),
                                                    topLeft = Offset(startX, 0f),
                                                    size = androidx.compose.ui.geometry.Size(fadeWidthPx, size.height),
                                                )
                                            }
                                        },
                                )
                            }
                        }
                    }

                    // Thin bottom horizontal scroll indicator when scrollable
                    if (scrollState.maxValue > 0 && layout.totalWidthDp > availableWidthDp) {
                        val trackHorizontalPadding = 10f
                        val trackWidthDp = (availableWidthDp - trackHorizontalPadding * 2f).coerceAtLeast(40f)
                        val viewportFraction = (availableWidthDp / layout.totalWidthDp).coerceIn(0.18f, 1f)
                        val thumbWidthDp = (trackWidthDp * viewportFraction).coerceIn(28f, trackWidthDp)
                        val scrollFraction = (scrollState.value.toFloat() / scrollState.maxValue.toFloat()).coerceIn(0f, 1f)
                        val thumbOffsetDp = (trackWidthDp - thumbWidthDp) * scrollFraction

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(surfaceColor)
                                .padding(horizontal = trackHorizontalPadding.dp, vertical = 4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(scrollTrackColor),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(start = thumbOffsetDp.dp)
                                        .width(thumbWidthDp.dp)
                                        .height(2.5.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(scrollThumbColor),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
