package com.betterbgu.app.feature.bgu4u

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.bgu4u.Bgu4uRules
import com.betterbgu.app.core.bgu4u.DistributionKind
import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.StudyCardShape
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradeDistributionSheet(
    state: DistributionSheetUiState,
    onDismiss: () -> Unit,
    onSelectCohort: (DistributionCohort) -> Unit,
    onSelectGradeType: (DistributionGradeType) -> Unit,
    onRetry: () -> Unit,
    onOpenOfficialPdf: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedBucketIndex by remember(state.cohort, state.effectiveGradeType, state.course.entity.id) {
        mutableStateOf<Int?>(null)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Header: Course title + matching student score
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        BidiText(
                            text = state.course.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val semLabel = Bgu4uRules.formatSemesterLabelHe(
                            state.course.entity.year,
                            state.course.entity.semester,
                        )
                        Text(
                            text = "${state.course.entity.courseCode} · $semLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    val studentPos = state.distribution?.studentPosition
                    if (studentPos != null) {
                        Spacer(modifier = Modifier.width(10.dp))
                        val tone = rememberBgu4uGradeTone(studentPos.score)
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            state.distribution.studentScoreLabel?.let { lbl ->
                                Text(
                                    text = lbl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = tone.container,
                            ) {
                                Text(
                                    text = formatScore(studentPos.score),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = tone.content,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }

                // Explicit Scope & Source Banner (always clear whether Final Course Grade vs Raw Exam Grade)
                val activeKind = state.distribution?.kind ?: expectedKindForSelection(state)
                val isExamBanner = activeKind.isExamGrade
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isExamBanner) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = activeKind.displayTitleHe,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isExamBanner) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                            )
                            Text(
                                text = activeKind.sourceSubtitleHe,
                                style = MaterialTheme.typography.labelSmall,
                                color = (if (isExamBanner) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                }).copy(alpha = 0.85f),
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = activeKind.badgeHe,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isExamBanner) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                // Row 1: Cohort / Moed Selector (color-only pills)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CohortPill(
                        label = "כלל הנבחנים",
                        selected = state.cohort == DistributionCohort.ALL,
                        onClick = { onSelectCohort(DistributionCohort.ALL) },
                        modifier = Modifier.weight(1f),
                    )
                    CohortPill(
                        label = "מועד א'",
                        selected = state.cohort == DistributionCohort.MOED_A,
                        onClick = { onSelectCohort(DistributionCohort.MOED_A) },
                        modifier = Modifier.weight(1f),
                    )
                    CohortPill(
                        label = "מועד ב'",
                        selected = state.cohort == DistributionCohort.MOED_B,
                        onClick = { onSelectCohort(DistributionCohort.MOED_B) },
                        modifier = Modifier.weight(1f),
                    )
                }

                // Row 2: Final Course Grade vs Exam Grade toggle
                if (state.cohort == DistributionCohort.ALL) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "התפלגות כלל הנבחנים מפורסמת במנהל תלמידים עבור ציון סופי בלבד. בחרו מועד א' או מועד ב' לצפייה גם בהתפלגות ציון הבחינה.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GradeTypePill(
                            label = "ציון סופי בקורס",
                            selected = state.gradeType == DistributionGradeType.FINAL,
                            useTertiary = false,
                            onClick = { onSelectGradeType(DistributionGradeType.FINAL) },
                            modifier = Modifier.weight(1f),
                        )
                        GradeTypePill(
                            label = "ציון בחינה / עבודה",
                            selected = state.gradeType == DistributionGradeType.EXAM,
                            useTertiary = true,
                            onClick = { onSelectGradeType(DistributionGradeType.EXAM) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Body: Loading / Error / Unavailable / Native Histogram + Stats
                when {
                    state.isLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(strokeWidth = 3.dp)
                                Text(
                                    text = if (state.effectiveGradeType == DistributionGradeType.EXAM) {
                                        "טוען התפלגות בחינה מהמרצה..."
                                    } else {
                                        "טוען התפלגות ציונים רשמית..."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    state.errorMessage != null -> {
                        Surface(
                            shape = StudyCardShape,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = state.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                TextButton(onClick = onRetry) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("נסה שוב")
                                }
                            }
                        }
                    }

                    state.isUnavailable || state.distribution == null -> {
                        Surface(
                            shape = StudyCardShape,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "לא פורסמה התפלגות עבור בחירה זו",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (state.effectiveGradeType == DistributionGradeType.EXAM) {
                                        "המרצה לא פרסם התפלגות בחינה נפרדת למועד זה. ניתן לצפות בהתפלגות הציון הסופי."
                                    } else {
                                        "אין נתוני התפלגות זמינים עבור מועד זה במנהל תלמידים."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    else -> {
                        val dist = state.distribution
                        val highlightColor = if (dist.kind.isExamGrade) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }

                        // Native 10-bucket Bar Histogram
                        Surface(
                            shape = StudyCardShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "התפלגות לפי טווח ציונים",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    val myIdx = dist.studentPosition?.bucketIndex ?: -1
                                    if (myIdx in dist.buckets.indices) {
                                        Text(
                                            text = "● הטווח שלך (${Bgu4uRules.formatBucketDisplayRange(dist.buckets[myIdx].label)})",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = highlightColor,
                                        )
                                    }
                                }

                                DistributionHistogramBars(
                                    buckets = dist.buckets,
                                    studentBucketIndex = dist.studentPosition?.bucketIndex ?: -1,
                                    selectedBucketIndex = selectedBucketIndex,
                                    highlightColor = highlightColor,
                                    onSelectBucket = { idx ->
                                        selectedBucketIndex = if (selectedBucketIndex == idx) null else idx
                                    },
                                )

                                HorizontalDivider(
                                    thickness = 0.75.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                )

                                val inspected = selectedBucketIndex?.let { dist.buckets.getOrNull(it) }
                                Text(
                                    text = if (inspected != null && dist.totalExaminees > 0) {
                                        val pct = (inspected.count * 100.0) / dist.totalExaminees.toDouble()
                                        "תחום ${Bgu4uRules.formatBucketDisplayRange(inspected.label)}: ${inspected.count} נבחנים (${String.format(Locale.US, "%.1f", pct)}%)"
                                    } else {
                                        "לחצו על עמודה לצפייה במספר הנבחנים ובאחוזים."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        // 4-Stat Grid
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StatTile(
                                label = "ממוצע",
                                value = dist.mean?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                                modifier = Modifier.weight(1f),
                            )
                            StatTile(
                                label = "סטיית תקן",
                                value = dist.stdDev?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StatTile(
                                label = "נבחנים",
                                value = dist.totalExaminees.toString(),
                                modifier = Modifier.weight(1f),
                            )
                            StatTile(
                                label = "אחוז עוברים",
                                value = dist.passRatePercent?.let { "${String.format(Locale.US, "%.1f", it)}%" } ?: "—",
                                modifier = Modifier.weight(1f),
                            )
                        }

                        // Student position vs class strip
                        dist.studentPosition?.deltaFromMean?.let { delta ->
                            val pct = dist.studentPosition.estimatedPercentile
                            val deltaStr = String.format(Locale.US, "%+.1f", delta)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "המיקום שלך ביחס לקורס",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    val summaryPos = buildString {
                                        append("$deltaStr מהממוצע")
                                        if (pct != null) append(" · אחוזון ~$pct")
                                    }
                                    Text(
                                        text = summaryPos,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (delta >= 0.0) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // Official Registrar PDF button
                OutlinedButton(
                    onClick = onOpenOfficialPdf,
                    enabled = !state.isOpeningPdf,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    if (state.isOpeningPdf) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.PictureAsPdf,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("פתח דוח התפלגות רשמי (PDF)")
                }
            }
        }
    }
}

@Composable
private fun DistributionHistogramBars(
    buckets: List<GradeDistributionBucket>,
    studentBucketIndex: Int,
    selectedBucketIndex: Int?,
    highlightColor: Color,
    onSelectBucket: (Int) -> Unit,
) {
    val maxCount = buckets.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
    val idleBarColor = highlightColor.copy(alpha = 0.30f)

    // Keep grade scale strictly LTR (0-55 on left -> 95+ on right)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            buckets.forEachIndexed { idx, bucket ->
                val isMine = idx == studentBucketIndex
                val isSelected = idx == selectedBucketIndex
                val fraction = (bucket.count.toFloat() / maxCount.toFloat()).coerceIn(0f, 1f)
                val barHeightDp = if (bucket.count == 0) 3.dp else (fraction * 116f).coerceAtLeast(8f).dp

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onSelectBucket(idx) }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Text(
                        text = bucket.count.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isMine || isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isMine) highlightColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.78f)
                            .height(barHeightDp)
                            .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                            .background(if (isMine) highlightColor else idleBarColor)
                            .let { mod ->
                                if (isSelected) {
                                    mod.background(
                                        color = if (isMine) highlightColor else highlightColor.copy(alpha = 0.55f),
                                    )
                                } else {
                                    mod
                                }
                            },
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = Bgu4uRules.formatBucketShortLabel(bucket.label),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isMine || isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isMine || isSelected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun CohortPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Tab, onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun GradeTypePill(
    label: String,
    selected: Boolean,
    useTertiary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = when {
        selected && useTertiary -> MaterialTheme.colorScheme.tertiaryContainer
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val fg = when {
        selected && useTertiary -> MaterialTheme.colorScheme.onTertiaryContainer
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Tab, onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private fun expectedKindForSelection(state: DistributionSheetUiState): DistributionKind {
    return when (state.effectiveGradeType) {
        DistributionGradeType.FINAL -> when (state.cohort) {
            DistributionCohort.ALL -> DistributionKind.FINAL_ALL
            DistributionCohort.MOED_A -> DistributionKind.FINAL_MOED_A
            DistributionCohort.MOED_B -> DistributionKind.FINAL_MOED_B
        }
        DistributionGradeType.EXAM -> when (state.cohort) {
            DistributionCohort.MOED_B -> DistributionKind.EXAM_MOED_B
            else -> DistributionKind.EXAM_MOED_A
        }
    }
}

private fun formatScore(score: Double): String {
    return if (score % 1.0 == 0.0) {
        score.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", score)
    }
}
