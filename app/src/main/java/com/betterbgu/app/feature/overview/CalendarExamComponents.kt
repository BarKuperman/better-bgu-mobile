package com.betterbgu.app.feature.overview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.exams.ExamMoedOption
import com.betterbgu.app.core.exams.GezerExamRules
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.GezerIcons
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.rememberCourseAccent
import java.time.LocalDate

@Composable
internal fun rememberCalendarExamAccentColor(
    courseAccentColorHex: String?,
    courseId: Long?,
): Color {
    val resolved = rememberCourseAccent(
        hex = courseAccentColorHex,
        courseId = courseId,
    )
    return resolved?.accent ?: MaterialTheme.colorScheme.primary
}

@Composable
private fun rememberExamGradePillColors(score: Double?): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    return when {
        score == null -> scheme.surfaceContainerHigh to scheme.onSurfaceVariant
        score >= 90.0 -> if (isDark) {
            Color(0xFF15382B) to Color(0xFF6EE7B7)
        } else {
            Color(0xFFDCFCE7) to Color(0xFF166534)
        }
        score >= 75.0 -> scheme.primaryContainer to scheme.onPrimaryContainer
        score >= 60.0 -> if (isDark) {
            Color(0xFF3A2E12) to Color(0xFFFCD34D)
        } else {
            Color(0xFFFEF3C7) to Color(0xFF92400E)
        }
        else -> scheme.errorContainer to scheme.onErrorContainer
    }
}

@Composable
internal fun CalendarMoedPill(
    moedDisplay: String,
    moedKind: CalendarExamMoedKind,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    when (moedKind) {
        CalendarExamMoedKind.MOED_A -> {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = scheme.primary,
                modifier = modifier,
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    BidiText(
                        text = moedDisplay,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onPrimary,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
        CalendarExamMoedKind.MIDTERM -> {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = scheme.tertiaryContainer,
                modifier = modifier,
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    BidiText(
                        text = moedDisplay,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onTertiaryContainer,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
        CalendarExamMoedKind.MOED_B_OR_SPECIAL -> {
            val borderColor = scheme.primary
            val fillColor = scheme.surfaceContainerHigh
            Box(
                modifier = modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(fillColor)
                    .drawBehind {
                        val strokePx = 1.4.dp.toPx()
                        val half = strokePx / 2f
                        drawRoundRect(
                            color = borderColor,
                            topLeft = Offset(half, half),
                            size = Size(size.width - strokePx, size.height - strokePx),
                            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                            style = Stroke(
                                width = strokePx,
                                pathEffect = PathEffect.dashPathEffect(
                                    floatArrayOf(4.dp.toPx(), 3.dp.toPx()),
                                    0f,
                                ),
                            ),
                        )
                    }
                    .padding(horizontal = 9.dp, vertical = 2.dp),
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    BidiText(
                        text = moedDisplay,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = borderColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarExamCard(
    row: CalendarExamRowUi,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val accentColor = rememberCalendarExamAccentColor(
        courseAccentColorHex = row.courseAccentColorHex,
        courseId = row.courseIdForAccent,
    )
    val containerColor = if (isSelected) {
        scheme.surfaceContainer
    } else {
        scheme.surfaceContainerLow
    }
    val border = if (isSelected) {
        BorderStroke(1.5.dp, scheme.primary)
    } else {
        BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f))
    }

    val isSecondaryMoed = row.moedKind == CalendarExamMoedKind.MOED_B_OR_SPECIAL

    Surface(
        onClick = onClick,
        shape = StudyCardShape,
        color = containerColor,
        border = border,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val stripWidth = 4.dp.toPx()
                    if (isSecondaryMoed) {
                        val dashHeight = 6.dp.toPx()
                        val gapHeight = 4.dp.toPx()
                        val step = dashHeight + gapHeight
                        var y = 0f
                        while (y < size.height) {
                            drawRect(
                                color = accentColor.copy(alpha = 0.72f),
                                topLeft = Offset(0f, y),
                                size = Size(stripWidth, (dashHeight).coerceAtMost(size.height - y)),
                            )
                            y += step
                        }
                    } else {
                        drawRect(
                            color = accentColor,
                            topLeft = Offset.Zero,
                            size = Size(stripWidth, size.height),
                        )
                    }
                }
                .padding(start = 15.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    CalendarMoedPill(
                        moedDisplay = row.moedDisplay,
                        moedKind = row.moedKind,
                    )
                    if (!row.gapLabel.isNullOrBlank() && row.moedKind != CalendarExamMoedKind.MOED_B_OR_SPECIAL) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = scheme.surfaceContainer,
                        ) {
                            Text(
                                text = row.gapLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                if (!row.gradeDisplay.isNullOrBlank()) {
                    val (pillBg, pillFg) = rememberExamGradePillColors(row.gradeValue)
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = pillBg,
                    ) {
                        Text(
                            text = row.gradeDisplay,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = pillFg,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (row.isPast) scheme.surfaceContainerHigh else scheme.primaryContainer,
                    ) {
                        Text(
                            text = row.countdownText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (row.isPast) scheme.onSurfaceVariant else scheme.onPrimaryContainer,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            BidiText(
                text = row.exam.courseName.ifBlank { row.exam.courseNumber },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            val hasMeta = !row.timeDisplay.isNullOrBlank() ||
                !row.locationDisplay.isNullOrBlank() ||
                row.isLocationUnassigned ||
                row.exam.courseNumber.isNotBlank()

            if (hasMeta) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (!row.timeDisplay.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Schedule,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = row.timeDisplay,
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }

                    when {
                        !row.locationDisplay.isNullOrBlank() -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.LocationOn,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                                BidiText(
                                    text = row.locationDisplay,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        row.isLocationUnassigned -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.LocationOn,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(14.dp),
                                )
                                BidiText(
                                    text = "טרם נקבע מקום",
                                    style = MaterialTheme.typography.labelMedium.copy(fontStyle = FontStyle.Italic),
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    if (row.timeDisplay.isNullOrBlank() && row.locationDisplay.isNullOrBlank() &&
                        !row.isLocationUnassigned && row.exam.courseNumber.isNotBlank()
                    ) {
                        Text(
                            text = row.exam.courseNumber,
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarExamDetailContent(
    row: CalendarExamRowUi,
    today: LocalDate,
    isSheet: Boolean,
    onAddToCalendar: () -> Unit,
    onOpenCourse: ((Long) -> Unit)?,
    onOpenExamsScreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val accentColor = rememberCalendarExamAccentColor(
        courseAccentColorHex = row.courseAccentColorHex,
        courseId = row.courseIdForAccent,
    )
    val dayLabel = DeadlineCalendarRules.formatDayHeader(row.examDate, today)

    val innerContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isSheet) Modifier.padding(horizontal = 20.dp, vertical = 4.dp) else Modifier),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Top badges + countdown/grade
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CalendarMoedPill(
                        moedDisplay = row.moedDisplay,
                        moedKind = row.moedKind,
                    )
                    if (!row.gapLabel.isNullOrBlank() && row.moedKind != CalendarExamMoedKind.MOED_B_OR_SPECIAL) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = scheme.surfaceContainer,
                        ) {
                            Text(
                                text = row.gapLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                if (!row.gradeDisplay.isNullOrBlank()) {
                    val (bg, fg) = rememberExamGradePillColors(row.gradeValue)
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = bg,
                    ) {
                        Text(
                            text = "Grade ${row.gradeDisplay}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = fg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (row.isPast) scheme.surfaceContainerHigh else scheme.primaryContainer,
                    ) {
                        Text(
                            text = row.countdownText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (row.isPast) scheme.onSurfaceVariant else scheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BidiText(
                    text = row.exam.courseName.ifBlank { row.exam.courseNumber },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                )
                val subtitle = buildList {
                    if (row.exam.courseNumber.isNotBlank()) add("Course ${row.exam.courseNumber}")
                    add(dayLabel)
                    if (row.exam.examDateText.isNotBlank()) add(row.exam.examDateText)
                }.joinToString(" · ")
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            // Time & Location info tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ExamDetailInfoTile(
                    label = "Time",
                    value = row.timeDisplay ?: "Time not published",
                    muted = row.timeDisplay.isNullOrBlank(),
                    modifier = Modifier.weight(1f),
                )
                ExamDetailInfoTile(
                    label = "Location",
                    value = when {
                        !row.locationDisplay.isNullOrBlank() -> row.locationDisplay
                        row.isLocationUnassigned -> "טרם נקבע מקום"
                        else -> "Not assigned yet"
                    },
                    muted = row.locationDisplay.isNullOrBlank(),
                    isBidi = true,
                    modifier = Modifier.weight(1f),
                )
            }

            val yearFormat = com.betterbgu.app.ui.theme.LocalAcademicYearFormat.current
            val extraMeta = buildList {
                row.campusDisplay?.let { add("Campus" to it) }
                row.exam.semesterTitle.takeIf { it.isNotBlank() }?.let {
                    add("Semester" to GezerExamRules.formatSemesterTitle(it, yearFormat))
                }
                row.exam.examPeriod.takeIf { it.isNotBlank() }?.let { add("Period" to it) }
                row.exam.groupNumber.takeIf { it.isNotBlank() }?.let { add("Group" to it) }
            }
            if (extraMeta.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = scheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        extraMeta.forEach { (label, value) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant,
                                )
                                BidiText(
                                    text = value,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Actions
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onAddToCalendar,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EventAvailable,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add to Calendar")
                }

                val matchedCourse = row.matchedCourse
                if (matchedCourse != null && onOpenCourse != null) {
                    OutlinedButton(
                        onClick = { onOpenCourse(matchedCourse.id) },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.School,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open Course")
                    }
                }

                OutlinedButton(
                    onClick = onOpenExamsScreen,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = GezerIcons.CarrotOutlined,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Exams & Gezer")
                }
            }
        }
    }

    if (isSheet) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            innerContent()
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = scheme.surfaceContainerLow,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(accentColor),
                    )
                    Box(modifier = Modifier.padding(18.dp)) {
                        innerContent()
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamDetailInfoTile(
    label: String,
    value: String,
    muted: Boolean,
    isBidi: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = scheme.surfaceContainer,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurfaceVariant,
            )
            if (isBidi) {
                BidiText(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontStyle = if (muted) FontStyle.Italic else FontStyle.Normal,
                    ),
                    fontWeight = if (muted) FontWeight.Normal else FontWeight.SemiBold,
                    color = if (muted) scheme.onSurfaceVariant else scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (muted) FontWeight.Normal else FontWeight.SemiBold,
                    fontStyle = if (muted) FontStyle.Italic else FontStyle.Normal,
                    color = if (muted) scheme.onSurfaceVariant else scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarExportSheet(
    deadlinesCount: Int,
    examMoedOptions: List<ExamMoedOption>,
    upcomingExams: List<ExamRecordEntity>,
    onDismiss: () -> Unit,
    onExport: (includeDeadlines: Boolean, selectedExamMoeds: Set<String>) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var includeDeadlines by remember(deadlinesCount) { mutableStateOf(deadlinesCount > 0) }
    var selectedMoeds by remember(examMoedOptions) {
        mutableStateOf(GezerExamRules.defaultSelectedMoeds(examMoedOptions))
    }

    val selectedExamsCount = remember(upcomingExams, selectedMoeds) {
        GezerExamRules.filterUpcomingBySelectedMoeds(upcomingExams, selectedMoeds).size
    }
    val totalSelectedCount = (if (includeDeadlines) deadlinesCount else 0) + selectedExamsCount

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Export to Calendar (.ics)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Choose which upcoming events to include in your calendar file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (deadlinesCount > 0) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { includeDeadlines = !includeDeadlines },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Tasks & Quizzes",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "$deadlinesCount upcoming",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Checkbox(
                            checked = includeDeadlines,
                            onCheckedChange = { includeDeadlines = it },
                        )
                    }
                }
            }

            if (examMoedOptions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Exams by Moed",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    examMoedOptions.forEach { option ->
                        val checked = option.moed in selectedMoeds
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    selectedMoeds = if (checked) {
                                        selectedMoeds - option.moed
                                    } else {
                                        selectedMoeds + option.moed
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                        BidiText(
                                            text = GezerExamRules.formatMoedDisplay(option.moed),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Text(
                                        text = "(${option.count})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isChecked ->
                                        selectedMoeds = if (isChecked) {
                                            selectedMoeds + option.moed
                                        } else {
                                            selectedMoeds - option.moed
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = { onExport(includeDeadlines, selectedMoeds) },
                    enabled = totalSelectedCount > 0,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1.6f),
                ) {
                    Text("Export ($totalSelectedCount)")
                }
            }
        }
    }
}
