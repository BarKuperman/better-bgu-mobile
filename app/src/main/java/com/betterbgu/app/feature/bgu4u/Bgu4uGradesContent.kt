package com.betterbgu.app.feature.bgu4u

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.bgu4u.Bgu4uSemesterKey
import com.betterbgu.app.core.bgu4u.Bgu4uSemesterSummary
import com.betterbgu.app.core.bgu4u.Bgu4uSittingChipKind
import com.betterbgu.app.core.network.bgu4u.Bgu4uGradeStatus
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.LocalAcademicYearFormat
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.rememberCourseAccent
import java.util.Locale

internal data class Bgu4uGradeTone(
    val container: Color,
    val content: Color,
)

@Composable
internal fun rememberBgu4uGradeTone(score: Double?): Bgu4uGradeTone {
    val scheme = MaterialTheme.colorScheme
    if (score == null) {
        return Bgu4uGradeTone(
            container = scheme.surfaceContainerHigh,
            content = scheme.onSurfaceVariant,
        )
    }
    val isDark = scheme.background.luminance() < 0.5f
    return when {
        score >= 88.0 -> if (isDark) {
            Bgu4uGradeTone(Color(0x2934D399), Color(0xFF6EE7B7))
        } else {
            Bgu4uGradeTone(Color(0xFFDCFCE7), Color(0xFF166534))
        }
        score >= 75.0 -> if (isDark) {
            Bgu4uGradeTone(Color(0x29FBBF24), Color(0xFFFCD34D))
        } else {
            Bgu4uGradeTone(Color(0xFFFEF3C7), Color(0xFF92400E))
        }
        score >= 56.0 -> Bgu4uGradeTone(scheme.primaryContainer, scheme.onPrimaryContainer)
        else -> Bgu4uGradeTone(scheme.errorContainer, scheme.onErrorContainer)
    }
}

@Composable
fun Bgu4uGradesContent(
    uiState: Bgu4uUiState,
    gridColumns: Int,
    listState: LazyListState = rememberLazyListState(),
    onSelectSemester: (Bgu4uSemesterKey) -> Unit,
    onOpenDistribution: (Bgu4uCourseCardModel) -> Unit,
    onOpenGezerExam: (semesterTitle: String, examId: String) -> Unit,
    onOpenTranscriptSheet: () -> Unit,
    onOpenCourse: (Long) -> Unit,
    onRefresh: () -> Unit,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasNoCachedDataYet = uiState.lastSyncedAtMs == 0L && uiState.totalCourseCount == 0

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        if (uiState.isInitialLoading) {
            Box(modifier = modifier.fillMaxSize())
        } else if (hasNoCachedDataYet && uiState.isRefreshing) {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    CircularProgressIndicator(strokeWidth = 3.dp)
                    Text(
                        text = "טוען ציונים ונק\"ז מ-BGU4U...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                uiState.error?.let { err ->
                    item(key = "bgu4u_error") {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                AppErrorBanner(
                                    error = err,
                                    onRetry = onRefresh,
                                    onDismiss = onDismissError,
                                )
                                if (uiState.needsCredentialUpdate) {
                                    TextButton(onClick = onOpenSettings) {
                                        Text("Update ID in Settings")
                                    }
                                }
                            }
                        }
                    }
                }

                if (uiState.totalCourseCount == 0 && !uiState.isRefreshing) {
                    item(key = "bgu4u_empty") {
                        Bgu4uEmptyState(onRefresh = onRefresh)
                    }
                } else {
                    // Official GPA & Credits Hero Card
                    uiState.summary?.let { summary ->
                        item(key = "bgu4u_summary_hero") {
                            Bgu4uOfficialGpaHeroCard(
                                officialGpa = summary.officialGpa,
                                officialCredits = summary.officialCredits,
                                degreeTitle = summary.degreeTitleHe?.takeIf { it.isNotBlank() }
                                    ?: summary.degreeTitleEn,
                                isExportingTranscript = uiState.isExportingTranscript,
                                onOpenTranscriptSheet = onOpenTranscriptSheet,
                            )
                        }
                    }

                    // Color-only Semester Filter Chips
                    if (uiState.semesters.isNotEmpty()) {
                        item(key = "bgu4u_semester_chips") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val yearFormat = LocalAcademicYearFormat.current
                                uiState.semesters.forEach { semKey ->
                                    val selected = semKey == uiState.selectedSemester
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainer
                                        },
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable(role = Role.Tab) { onSelectSemester(semKey) },
                                    ) {
                                        Text(
                                            text = semKey.displayLabel(yearFormat),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Selected Semester Summary Strip
                    uiState.selectedSemesterSummary?.let { semSummary ->
                        item(key = "bgu4u_sem_strip") {
                            Bgu4uSemesterSummaryStrip(summary = semSummary)
                        }
                    }

                    // Course Cards (1-col on phone/medium, 2-col on expanded tablets)
                    val courses = uiState.visibleCourses
                    if (gridColumns <= 1) {
                        items(
                            count = courses.size,
                            key = { idx -> courses[idx].entity.id },
                        ) { idx ->
                            Bgu4uCourseCard(
                                model = courses[idx],
                                onOpenDistribution = { onOpenDistribution(courses[idx]) },
                                onOpenGezerExam = onOpenGezerExam,
                                onOpenCourse = onOpenCourse,
                            )
                        }
                    } else {
                        val rows = courses.chunked(gridColumns)
                        items(
                            count = rows.size,
                            key = { idx -> "row_${rows[idx].first().entity.id}" },
                        ) { idx ->
                            val rowItems = rows[idx]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                rowItems.forEach { item ->
                                    Box(modifier = Modifier.weight(1f)) {
                                        Bgu4uCourseCard(
                                            model = item,
                                            onOpenDistribution = { onOpenDistribution(item) },
                                            onOpenGezerExam = onOpenGezerExam,
                                            onOpenCourse = onOpenCourse,
                                        )
                                    }
                                }
                                repeat(gridColumns - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Bgu4uOfficialGpaHeroCard(
    officialGpa: Double?,
    officialCredits: Double?,
    degreeTitle: String?,
    isExportingTranscript: Boolean,
    onOpenTranscriptSheet: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "ממוצע מצטבר משוקלל · BGU4U",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = officialGpa?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (officialCredits != null) {
                            Text(
                                text = "${formatCredits(officialCredits)} נק\"ז",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !isExportingTranscript, role = Role.Button) {
                            onOpenTranscriptSheet()
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isExportingTranscript) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.PictureAsPdf,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        Text(
                            text = "גיליון PDF",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            if (!degreeTitle.isNullOrBlank()) {
                BidiText(
                    text = degreeTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bgu4uSemesterSummaryStrip(
    summary: Bgu4uSemesterSummary,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (summary.key.year == 0) {
                    "${formatCredits(summary.totalCredits)} נק\"ז פטורים"
                } else {
                    "${formatCredits(summary.totalCredits)} נק\"ז בסמסטר"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (summary.weightedAverage != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "ממוצע סמסטר:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = String.format(Locale.US, "%.2f", summary.weightedAverage),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            } else if (summary.key.year > 0) {
                Text(
                    text = "טרם פורסמו ציונים",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bgu4uCourseCard(
    model: Bgu4uCourseCardModel,
    onOpenDistribution: () -> Unit,
    onOpenGezerExam: (semesterTitle: String, examId: String) -> Unit,
    onOpenCourse: (Long) -> Unit,
) {
    val matchedCourse = model.matchedCourse
    val courseAccent = matchedCourse?.let {
        rememberCourseAccent(it.accentColorHex, it.id)
    }
    val accentBarColor = courseAccent?.accent ?: MaterialTheme.colorScheme.primary

    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Draw the 4dp start accent strip via drawBehind instead of Row(height(IntrinsicSize.Min))
        // so multi-line FlowRow sitting chips (e.g. Moed A + Midterm 1 + Midterm 2) never clip.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val barWidthPx = 4.dp.toPx()
                    val leftX = if (layoutDirection == LayoutDirection.Rtl) size.width - barWidthPx else 0f
                    drawRect(
                        color = accentBarColor,
                        topLeft = Offset(leftX, 0f),
                        size = Size(barWidthPx, size.height),
                    )
                }
                .padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .let { base ->
                                if (matchedCourse != null) {
                                    base.clickable { onOpenCourse(matchedCourse.id) }
                                } else {
                                    base
                                }
                            },
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        BidiText(
                            text = model.displayTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val metaLine = buildString {
                            if (model.displayLecturer.isNotBlank()) {
                                append(model.displayLecturer)
                                append(" · ")
                            }
                            append(model.entity.courseCode)
                        }
                        BidiText(
                            text = metaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Bgu4uGradeStatusBadge(
                            status = model.status,
                            numericGrade = model.entity.numericGrade,
                        )
                        if (model.entity.credits > 0.0) {
                            Text(
                                text = "${formatCredits(model.entity.credits)} נק\"ז",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (model.sittingChips.isNotEmpty() || model.canShowDistribution) {
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            model.sittingChips.forEach { chip ->
                                val chipBg = when (chip.kind) {
                                    Bgu4uSittingChipKind.MIDTERM -> MaterialTheme.colorScheme.tertiaryContainer
                                    Bgu4uSittingChipKind.EXAM,
                                    Bgu4uSittingChipKind.FINAL_MOED,
                                    -> MaterialTheme.colorScheme.surfaceContainer
                                }
                                val chipFg = when (chip.kind) {
                                    Bgu4uSittingChipKind.MIDTERM -> MaterialTheme.colorScheme.onTertiaryContainer
                                    Bgu4uSittingChipKind.EXAM -> MaterialTheme.colorScheme.onSurface
                                    Bgu4uSittingChipKind.FINAL_MOED -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                val gezerExamId = chip.gezerExamId
                                val gezerSemTitle = chip.gezerSemesterTitle
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = chipBg,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .then(
                                            if (gezerExamId != null && !gezerSemTitle.isNullOrBlank()) {
                                                Modifier.clickable(role = Role.Button) {
                                                    onOpenGezerExam(gezerSemTitle, gezerExamId)
                                                }
                                            } else {
                                                Modifier
                                            },
                                        ),
                                ) {
                                    Text(
                                        text = "${chip.label}: ${chip.gradeText}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (chip.kind == Bgu4uSittingChipKind.MIDTERM) {
                                            FontWeight.SemiBold
                                        } else {
                                            FontWeight.Normal
                                        },
                                        color = chipFg,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }

                        if (model.canShowDistribution) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(role = Role.Button) { onOpenDistribution() },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.BarChart,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "התפלגות",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
        }
    }
}

@Composable
private fun Bgu4uGradeStatusBadge(
    status: Bgu4uGradeStatus,
    numericGrade: Int?,
) {
    val (label, container, content) = when (status) {
        Bgu4uGradeStatus.GRADED -> {
            val tone = rememberBgu4uGradeTone(numericGrade?.toDouble())
            Triple(numericGrade?.toString() ?: "—", tone.container, tone.content)
        }
        Bgu4uGradeStatus.PENDING -> Triple(
            "טרם פורסם",
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Bgu4uGradeStatus.PASS -> {
            val tone = rememberBgu4uGradeTone(95.0)
            Triple("עובר", tone.container, tone.content)
        }
        Bgu4uGradeStatus.EXEMPT -> Triple(
            "פטור",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        Bgu4uGradeStatus.FAILED -> Triple(
            "נכשל",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        Bgu4uGradeStatus.TUITION_HOLD -> Triple(
            "חוב שכ\"ל",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = container,
    ) {
        Text(
            text = label,
            style = if (status == Bgu4uGradeStatus.GRADED) {
                MaterialTheme.typography.titleSmall
            } else {
                MaterialTheme.typography.labelSmall
            },
            fontWeight = FontWeight.Bold,
            color = content,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun Bgu4uEmptyState(
    onRefresh: () -> Unit,
) {
    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "אין עדיין ציונים מסונכרנים מ-BGU4U",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "משכו למטה או לחצו לרענון כדי לטעון את כל הקורסים, הנק\"ז, הציונים והממוצע.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("סנכרן עכשיו")
            }
        }
    }
}

private fun formatCredits(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}
