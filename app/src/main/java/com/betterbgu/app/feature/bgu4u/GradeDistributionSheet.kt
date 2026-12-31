package com.betterbgu.app.feature.bgu4u

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.betterbgu.app.core.bgu4u.Bgu4uRules
import com.betterbgu.app.core.bgu4u.DistributionCohortOption
import com.betterbgu.app.core.bgu4u.DistributionKind
import com.betterbgu.app.core.network.bgu4u.Bgu4uSittingType
import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.StudyCardShape
import java.util.Locale

/**
 * Full-screen Grade Distribution view for a BGU4U course.
 *
 * Uses a full-screen [Dialog] (no accidental swipe-to-dismiss), permanently mounted fixed-height
 * 2-row controls (zero vertical shift when toggling cohorts or grade types), a slim 2.5dp
 * top progress bar that dims existing chart data in-place while loading, and smooth animated
 * histogram bar transitions.
 */
@Composable
fun GradeDistributionSheet(
    state: DistributionSheetUiState,
    onDismiss: () -> Unit,
    onSelectCohort: (DistributionCohortOption) -> Unit,
    onSelectGradeType: (DistributionGradeType) -> Unit,
    onRetry: () -> Unit,
    onOpenOfficialPdf: () -> Unit,
    onShareImage: () -> Unit,
    onShareOfficialPdf: () -> Unit,
    onOpenGezerExam: (semesterTitle: String, examId: String) -> Unit,
) {
    var selectedBucketIndex by remember(state.cohort.id, state.effectiveGradeType, state.course.entity.id) {
        mutableStateOf<Int?>(null)
    }
    var showShareMenu by remember { mutableStateOf(false) }

    val expectedKind = expectedKindForSelection(state)
    val isExamIntent = expectedKind.isExamGrade
    val finalDisabled = !state.cohort.supportsFinalGrade
    val examDisabled = !state.cohort.supportsExamGrade

    val activeScore = state.distribution?.studentPosition?.score ?: state.previewStudentScore
    val activeScoreLabel = state.distribution?.studentScoreLabel ?: state.previewStudentScoreLabel
    val gezerTarget = state.matchedGezerExam?.takeIf { it.semesterTitle.isNotBlank() }

    val contentAlpha by animateFloatAsState(
        targetValue = if (state.isLoading && state.distribution != null) 0.48f else 1f,
        animationSpec = tween(durationMillis = 160),
        label = "distributionContentAlpha",
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Top App Bar: Back button, course title/subtitle, prominent student grade pill, and PDF action
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "חזור",
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                BidiText(
                                    text = state.course.displayTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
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
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            // Prominent Student Grade Badge (updates live with selected cohort/type; taps jump to Gezer)
                            if (activeScore != null) {
                                val tone = rememberBgu4uGradeTone(activeScore)
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = tone.container,
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .then(
                                            if (gezerTarget != null) {
                                                Modifier.clickable(role = Role.Button) {
                                                    onOpenGezerExam(gezerTarget.semesterTitle, gezerTarget.id)
                                                }
                                            } else {
                                                Modifier
                                            },
                                        ),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "שלך",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tone.content.copy(alpha = 0.85f),
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                            Text(
                                                text = formatScore(activeScore),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = tone.content,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }
                            }

                            // Compact Share Button (1-tap PNG on exam/midterm views; PNG/PDF menu on registrar views)
                            if (state.distribution != null) {
                                val canSharePdf = state.activeTerm != null && !state.distribution.kind.isExamGrade
                                Box(modifier = Modifier.padding(end = 6.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                        ),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable(enabled = !state.isSharing) {
                                                if (canSharePdf) {
                                                    showShareMenu = true
                                                } else {
                                                    onShareImage()
                                                }
                                            },
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (state.isSharing) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Outlined.Share,
                                                    contentDescription = "שתף התפלגות",
                                                    modifier = Modifier.size(18.dp),
                                                    tint = MaterialTheme.colorScheme.onSurface,
                                                )
                                            }
                                        }
                                    }

                                    DropdownMenu(
                                        expanded = showShareMenu,
                                        onDismissRequest = { showShareMenu = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("שתף כתמונה (PNG)") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.Image,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                showShareMenu = false
                                                onShareImage()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("שתף דוח PDF רשמי") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.PictureAsPdf,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                showShareMenu = false
                                                onShareOfficialPdf()
                                            },
                                        )
                                    }
                                }
                            }

                            // Compact PDF Action Button in Top Bar (available for Registrar-backed cohorts)
                            if (state.activeTerm != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .padding(end = 4.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = !state.isOpeningPdf, onClick = onOpenOfficialPdf),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (state.isOpeningPdf) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Outlined.PictureAsPdf,
                                                contentDescription = "פתח דוח התפלגות רשמי (PDF)",
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )

                        // Pinned Fixed-Height 2-Row Controls (NEVER shift height on any selection!)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            // Row 1: Cohort Segmented Track (fixed height; horizontally scrollable when >3 cohorts)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                val cohorts = state.availableCohorts
                                if (cohorts.size <= 3) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        cohorts.forEach { option ->
                                            CohortSegment(
                                                label = option.label,
                                                selected = state.cohort.id == option.id,
                                                useTertiary = option.isMidterm,
                                                compactHorizontalPadding = true,
                                                onClick = { onSelectCohort(option) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        cohorts.forEach { option ->
                                            CohortSegment(
                                                label = option.label,
                                                selected = state.cohort.id == option.id,
                                                useTertiary = option.isMidterm,
                                                compactHorizontalPadding = false,
                                                onClick = { onSelectCohort(option) },
                                            )
                                        }
                                    }
                                }
                            }

                            // Row 2: Final Course Grade vs. Exam Grade (ALWAYS mounted at fixed height!)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                GradeTypePill(
                                    label = "ציון סופי",
                                    selected = !isExamIntent,
                                    enabled = !finalDisabled,
                                    useTertiary = false,
                                    onClick = { onSelectGradeType(DistributionGradeType.FINAL) },
                                    modifier = Modifier.weight(1f),
                                )
                                GradeTypePill(
                                    label = "ציון בחינה",
                                    selected = isExamIntent,
                                    enabled = !examDisabled,
                                    useTertiary = true,
                                    onClick = { onSelectGradeType(DistributionGradeType.EXAM) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        // Zero-layout-shift 2.5dp Loading Indicator Slot
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp),
                        ) {
                            if (state.isLoading) {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxSize(),
                                    color = if (isExamIntent) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    trackColor = Color.Transparent,
                                )
                            } else {
                                HorizontalDivider(
                                    thickness = 0.75.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                )
                            }
                        }
                    }

                    // Scrollable Body (concentric max-width for tablets)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .widthIn(max = 680.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Compact 1-Line Source & Type Strip
                        val shownKind = if (state.isLoading) expectedKind else (state.distribution?.kind ?: expectedKind)
                        val shownTitle = if (state.isLoading) {
                            expectedTitleForSelection(state, expectedKind)
                        } else {
                            state.distribution?.displayTitle ?: expectedTitleForSelection(state, shownKind)
                        }
                        val shownSubtitle = if (state.isLoading) {
                            expectedKind.sourceSubtitleHe
                        } else {
                            state.distribution?.sourceSubtitle ?: shownKind.sourceSubtitleHe
                        }
                        CompactSourceStrip(
                            isExam = shownKind.isExamGrade,
                            title = shownTitle,
                            subtitle = shownSubtitle,
                        )

                        when {
                            // First-ever load before any chart exists: fixed-height skeleton so nothing jumps
                            state.isLoading && state.distribution == null -> {
                                LoadingDistributionSkeleton(isExam = isExamIntent)
                            }

                            !state.isLoading && state.errorMessage != null -> {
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
                                            Icon(
                                                imageVector = Icons.Outlined.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("נסה שוב")
                                        }
                                    }
                                }
                            }

                            !state.isLoading && (state.isUnavailable || state.distribution == null) -> {
                                UnavailableDistributionCard(isExam = isExamIntent)
                            }

                            state.distribution != null -> {
                                val dist = state.distribution
                                val highlightColor = if (dist.kind.isExamGrade) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }

                                // Interactive 10-Bucket Histogram Card (dims cleanly in-place while refreshing)
                                Surface(
                                    shape = StudyCardShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(contentAlpha),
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

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            val inspected = selectedBucketIndex?.let { dist.buckets.getOrNull(it) }
                                            Text(
                                                text = if (inspected != null && dist.totalExaminees > 0) {
                                                    val pct = (inspected.count * 100.0) / dist.totalExaminees.toDouble()
                                                    "טווח ${Bgu4uRules.formatBucketDisplayRange(inspected.label)}: ${inspected.count} נבחנים (${String.format(Locale.US, "%.1f", pct)}%)"
                                                } else {
                                                    "לחצו על עמודה לפרטי הטווח"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (!dist.examDate.isNullOrBlank()) {
                                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                                    Text(
                                                        text = dist.examDate,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Compact 4-Column Metric Strip
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(contentAlpha),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CompactStatTile(
                                        label = "ממוצע",
                                        value = dist.mean?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                                        modifier = Modifier.weight(1f),
                                    )
                                    CompactStatTile(
                                        label = "סטיית תקן",
                                        value = dist.stdDev?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                                        modifier = Modifier.weight(1f),
                                    )
                                    CompactStatTile(
                                        label = "נבחנים",
                                        value = dist.totalExaminees.toString(),
                                        modifier = Modifier.weight(1f),
                                    )
                                    CompactStatTile(
                                        label = "עוברים",
                                        value = dist.passRatePercent?.let {
                                            "${String.format(Locale.US, "%.1f", it)}%"
                                        } ?: "—",
                                        modifier = Modifier.weight(1f),
                                    )
                                }

                                // Student Position vs. Class Card (single-line values, never wraps)
                                val delta = dist.studentPosition?.deltaFromMean
                                if (delta != null) {
                                    val pct = dist.studentPosition.estimatedPercentile
                                    val deltaStr = String.format(Locale.US, "%+.1f", delta)
                                    val deltaToneColor = if (delta >= 0.0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .alpha(contentAlpha)
                                            .clip(RoundedCornerShape(16.dp))
                                            .then(
                                                if (gezerTarget != null) {
                                                    Modifier.clickable(role = Role.Button) {
                                                        onOpenGezerExam(gezerTarget.semesterTitle, gezerTarget.id)
                                                    }
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 11.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            val subtitle = buildString {
                                                append("המיקום שלך ביחס לקורס")
                                                if (!activeScoreLabel.isNullOrBlank()) {
                                                    append(" · ")
                                                    append(activeScoreLabel)
                                                }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (gezerTarget != null) {
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text(
                                                        text = "צפה ב-Gezer",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                                        Text(
                                                            text = deltaStr,
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = deltaToneColor,
                                                            maxLines = 1,
                                                        )
                                                    }
                                                    Text(
                                                        text = "מהממוצע",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = deltaToneColor,
                                                        maxLines = 1,
                                                    )
                                                }
                                                if (pct != null) {
                                                    Surface(
                                                        shape = RoundedCornerShape(999.dp),
                                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    ) {
                                                        Text(
                                                            text = "אחוזון ~$pct",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else if (activeScore == null && !state.cohort.isAll) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .alpha(contentAlpha)
                                            .clip(RoundedCornerShape(16.dp))
                                            .then(
                                                if (gezerTarget != null) {
                                                    Modifier.clickable(role = Role.Button) {
                                                        onOpenGezerExam(gezerTarget.semesterTitle, gezerTarget.id)
                                                    }
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "אין ציון אישי רשום למועד זה — מוצגת התפלגות הכיתה בלבד.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (gezerTarget != null) {
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "צפה ב-Gezer",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary,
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
            }
        }
    }
}

@Composable
private fun CompactSourceStrip(
    isExam: Boolean,
    title: String,
    subtitle: String,
) {
    val container = if (isExam) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val content = if (isExam) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val dot = if (isExam) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.primary
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = container,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dot),
            )
            Text(
                text = "$title · $subtitle",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LoadingDistributionSkeleton(isExam: Boolean) {
    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(236.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    strokeWidth = 3.dp,
                    color = if (isExam) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = if (isExam) "טוען התפלגות בחינה מהמרצה..." else "טוען התפלגות ציונים רשמית...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun UnavailableDistributionCard(isExam: Boolean) {
    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(236.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.BarChart,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "לא פורסמה התפלגות עבור בחירה זו",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isExam) {
                    "המרצה לא פרסם התפלגות בחינה נפרדת למועד זה. ניתן לצפות בהתפלגות הציון הסופי."
                } else {
                    "אין נתוני התפלגות זמינים עבור מועד זה במנהל תלמידים."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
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
                .height(172.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            buckets.forEachIndexed { idx, bucket ->
                val isMine = idx == studentBucketIndex
                val isSelected = idx == selectedBucketIndex
                val fraction = (bucket.count.toFloat() / maxCount.toFloat()).coerceIn(0f, 1f)
                val targetHeightDp = if (bucket.count == 0) 3.dp else (fraction * 118f).coerceAtLeast(9f).dp
                val animatedBarHeight by animateDpAsState(
                    targetValue = targetHeightDp,
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                    label = "histBar_$idx",
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
                        )
                        .clickable { onSelectBucket(idx) }
                        .padding(vertical = 3.dp),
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
                            .fillMaxWidth(0.76f)
                            .height(animatedBarHeight)
                            .clip(
                                RoundedCornerShape(
                                    topStart = 5.dp,
                                    topEnd = 5.dp,
                                    bottomStart = 2.dp,
                                    bottomEnd = 2.dp,
                                ),
                            )
                            .background(
                                when {
                                    isMine -> highlightColor
                                    isSelected -> highlightColor.copy(alpha = 0.62f)
                                    else -> idleBarColor
                                },
                            ),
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
private fun CohortSegment(
    label: String,
    selected: Boolean,
    useTertiary: Boolean = false,
    compactHorizontalPadding: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedBg = if (useTertiary) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val selectedFg = if (useTertiary) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) selectedBg else Color.Transparent,
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Tab, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) selectedFg else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = if (compactHorizontalPadding) 6.dp else 12.dp),
            )
        }
    }
}

@Composable
private fun GradeTypePill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    useTertiary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = when {
        selected && useTertiary -> MaterialTheme.colorScheme.tertiaryContainer
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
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
            .height(40.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Tab, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

@Composable
private fun CompactStatTile(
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
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun expectedKindForSelection(state: DistributionSheetUiState): DistributionKind {
    return when (state.effectiveGradeType) {
        DistributionGradeType.FINAL -> when (state.cohort.sittingType) {
            null -> DistributionKind.FINAL_ALL
            Bgu4uSittingType.MOED_A -> DistributionKind.FINAL_MOED_A
            Bgu4uSittingType.MOED_B -> DistributionKind.FINAL_MOED_B
            Bgu4uSittingType.MOED_C -> DistributionKind.FINAL_MOED_C
            Bgu4uSittingType.MOED_D -> DistributionKind.FINAL_MOED_D
            Bgu4uSittingType.MIDTERM -> DistributionKind.EXAM_MIDTERM
            Bgu4uSittingType.OTHER -> DistributionKind.FINAL_ALL
        }
        DistributionGradeType.EXAM -> when (state.cohort.sittingType) {
            Bgu4uSittingType.MOED_B -> DistributionKind.EXAM_MOED_B
            Bgu4uSittingType.MOED_C -> DistributionKind.EXAM_MOED_C
            Bgu4uSittingType.MOED_D -> DistributionKind.EXAM_MOED_D
            Bgu4uSittingType.MIDTERM -> DistributionKind.EXAM_MIDTERM
            else -> DistributionKind.EXAM_MOED_A
        }
    }
}

private fun expectedTitleForSelection(
    state: DistributionSheetUiState,
    kind: DistributionKind,
): String {
    return if (state.cohort.isMidterm) {
        "ציון בחינה · ${state.cohort.label}"
    } else {
        kind.displayTitleHe
    }
}

private fun formatScore(score: Double): String {
    return if (score % 1.0 == 0.0) {
        score.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", score)
    }
}
