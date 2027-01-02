package com.betterbgu.app.feature.bgu4u

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.betterbgu.app.core.bgu4u.Bgu4uRules
import com.betterbgu.app.core.bgu4u.BguCampus
import com.betterbgu.app.core.bgu4u.BguCatalogTerm
import com.betterbgu.app.core.bgu4u.BguCourseCatalogRules
import com.betterbgu.app.core.bgu4u.DistributionCohortOption
import com.betterbgu.app.core.bgu4u.DistributionKind
import com.betterbgu.app.core.bgu4u.GradeBandShares
import com.betterbgu.app.core.network.bgu4u.Bgu4uDistributionTerm
import com.betterbgu.app.core.network.bgu4u.Bgu4uSittingType
import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.StudyCardShape
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Unified full-screen Grade Distribution view for both enrolled BGU4U courses and Historical
 * Grade Distribution Search courses.
 *
 * Uses a full-screen [Dialog] (no accidental swipe-to-dismiss), pinned zero-jump controls
 * (term switcher + cohort segmented track + enrolled-only Final/Exam pills), a slim 2.5dp
 * top progress bar that dims existing chart data in-place while loading, smooth animated
 * histogram bars, and an optional on-demand Multi-Year Comparison card.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradeDistributionSheet(
    state: DistributionSheetUiState,
    onDismiss: () -> Unit,
    onSelectCohort: (DistributionCohortOption) -> Unit,
    onSelectGradeType: (DistributionGradeType) -> Unit,
    onSelectTerm: (year: Int, semester: Int) -> Unit,
    onStepTerm: (delta: Int) -> Unit,
    onToggleMultiYearComparison: () -> Unit,
    onSelectMultiYearCohort: (Bgu4uDistributionTerm) -> Unit = {},
    onSelectMultiYearSeason: (Int?) -> Unit = {},
    onSelectMultiYearMetric: (MultiYearTrendMetric) -> Unit = {},
    onLoadMoreMultiYearTerms: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onRetry: () -> Unit,
    onOpenOfficialPdf: () -> Unit,
    onShareImage: () -> Unit,
    onShareOfficialPdf: () -> Unit,
    onOpenGezerExam: (semesterTitle: String, examId: String) -> Unit,
) {
    val windowLayout = LocalWindowLayoutInfo.current
    val useTabletTwoPane = GradeDistributionLayoutRules.supportsTwoPane(windowLayout.widthDp)
    val showActionLabels = GradeDistributionLayoutRules.showTopBarActionLabels(windowLayout.widthDp)
    val useSingleRowToolbar = GradeDistributionLayoutRules.useSingleRowFilterToolbar(windowLayout.widthDp)
    val secondaryPaneWidth = GradeDistributionLayoutRules.secondaryPaneWidthDp(windowLayout.widthDp).dp

    var selectedBucketIndex by remember(
        state.cohort.id,
        state.effectiveGradeType,
        state.courseCode,
        state.year,
        state.semester,
        state.campus,
    ) {
        mutableStateOf<Int?>(null)
    }
    var selectedBandFilter by remember(
        state.cohort.id,
        state.effectiveGradeType,
        state.courseCode,
        state.year,
        state.semester,
        state.campus,
    ) {
        mutableStateOf<GradeBandFilter?>(null)
    }
    var showShareMenu by remember { mutableStateOf(false) }
    var showTermPicker by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val bodyListState = rememberLazyListState()
    val secondaryListState = rememberLazyListState()
    val showCollapsedTitle by remember {
        derivedStateOf { bodyListState.firstVisibleItemIndex > 0 }
    }

    val activeFetchedAtMs = state.distribution?.fetchedAtMs ?: 0L
    LaunchedEffect(activeFetchedAtMs) {
        nowMs = System.currentTimeMillis()
        if (activeFetchedAtMs <= 0L) return@LaunchedEffect
        while (true) {
            delay(60_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(state.multiYearComparison.isExpanded, useTabletTwoPane) {
        if (state.multiYearComparison.isExpanded && !useTabletTwoPane) {
            val lastIdx = (bodyListState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            bodyListState.animateScrollToItem(lastIdx)
        }
    }

    val expectedKind = expectedKindForSelection(state)
    val isExamIntent = expectedKind.isExamGrade
    val finalDisabled = !state.cohort.supportsFinalGrade
    val examDisabled = !state.cohort.supportsExamGrade

    val activeScore = state.distribution?.studentPosition?.score ?: state.previewStudentScore
    val activeScoreLabel = state.distribution?.studentScoreLabel ?: state.previewStudentScoreLabel
    val gezerTarget = state.matchedGezerExam?.takeIf { it.semesterTitle.isNotBlank() }

    val currentMaxYear = remember(state.offeredTerms) {
        val todayYear = LocalDate.now(ZoneId.of("Asia/Jerusalem")).year + 1
        maxOf(state.offeredTerms.firstOrNull()?.year ?: todayYear, todayYear)
    }
    val canStepOlder = remember(state.year, state.semester, state.offeredTerms, currentMaxYear) {
        BguCourseCatalogRules.stepTerm(
            current = state.activeCatalogTerm,
            delta = -1,
            offeredTerms = state.offeredTerms,
            minYear = 1998,
            maxYear = currentMaxYear,
        ) != null
    }
    val canStepNewer = remember(state.year, state.semester, state.offeredTerms, currentMaxYear) {
        BguCourseCatalogRules.stepTerm(
            current = state.activeCatalogTerm,
            delta = 1,
            offeredTerms = state.offeredTerms,
            minYear = 1998,
            maxYear = currentMaxYear,
        ) != null
    }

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
                    val maxContainerWidth = if (useTabletTwoPane) {
                        GradeDistributionLayoutRules.WORKSPACE_MAX_WIDTH_DP.dp
                    } else {
                        GradeDistributionLayoutRules.COMPACT_MAX_WIDTH_DP.dp
                    }

                    // Pinned Top Action Bar (compact collapsing header on phone/medium; full-width identity bar on tablet)
                    Column(
                        modifier = Modifier
                            .widthIn(max = maxContainerWidth)
                            .fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = if (useTabletTwoPane) 14.dp else 8.dp,
                                    vertical = if (useTabletTwoPane) 8.dp else 6.dp,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "חזור",
                                )
                            }

                            if (useTabletTwoPane) {
                                TabletTopBarCourseIdentity(
                                    title = state.displayTitle,
                                    courseCode = state.courseCode,
                                    primaryCourseCode = state.primaryCourseCode,
                                    departmentNameHe = state.departmentNameHe,
                                    campus = state.campus,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 6.dp),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = showCollapsedTitle,
                                        enter = fadeIn(tween(150)),
                                        exit = fadeOut(tween(120)),
                                    ) {
                                        BidiText(
                                            text = state.displayTitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            // Prominent Student Grade Badge (shown only when viewing student's own sitting)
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
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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

                            // Compact Refresh Button (re-fetches histogram & invalidates cached Registrar PDF)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                ),
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !state.isLoading, onClick = onRefresh),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = "רענן התפלגות",
                                        modifier = Modifier.size(18.dp),
                                        tint = if (state.isLoading) {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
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
                                        Row(
                                            modifier = Modifier.padding(
                                                horizontal = if (showActionLabels) 12.dp else 10.dp,
                                                vertical = 8.dp,
                                            ),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                                            if (showActionLabels) {
                                                Text(
                                                    text = "שתף",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    softWrap = false,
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
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    ),
                                    modifier = Modifier
                                        .padding(end = 4.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = !state.isOpeningPdf, onClick = onOpenOfficialPdf),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(
                                            horizontal = if (showActionLabels) 12.dp else 10.dp,
                                            vertical = 8.dp,
                                        ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                                        if (showActionLabels) {
                                            Text(
                                                text = "PDF רשמי",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Zero-layout-shift 2.5dp Loading Indicator Slot directly under Top App Bar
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
                    val updatedLabel = if (!state.isLoading && activeFetchedAtMs > 0L) {
                        Bgu4uRules.formatHebrewLastUpdated(activeFetchedAtMs, nowMs)
                            .takeIf { it.isNotBlank() }
                            ?.let { "עודכן $it" }
                    } else {
                        null
                    }

                    if (useTabletTwoPane) {
                        // Unified Horizontal Tablet Filter Toolbar
                        TabletFilterToolbar(
                            state = state,
                            isExamIntent = isExamIntent,
                            finalDisabled = finalDisabled,
                            examDisabled = examDisabled,
                            canStepOlder = canStepOlder,
                            canStepNewer = canStepNewer,
                            useSingleRow = useSingleRowToolbar,
                            onStepOlder = { onStepTerm(-1) },
                            onStepNewer = { onStepTerm(1) },
                            onOpenPicker = { showTermPicker = true },
                            onSelectCohort = onSelectCohort,
                            onSelectGradeType = onSelectGradeType,
                            modifier = Modifier
                                .widthIn(max = maxContainerWidth)
                                .fillMaxWidth(),
                        )

                        // Two-Pane Tablet Analytics Workspace (Primary 60% Start + Multi-Year 40% End)
                        Row(
                            modifier = Modifier
                                .widthIn(max = maxContainerWidth)
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(GradeDistributionLayoutRules.PANE_GAP_DP.dp),
                        ) {
                            // Primary Pane (Start / Right in RTL): Current Semester Deep Dive
                            LazyColumn(
                                state = bodyListState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                contentPadding = PaddingValues(top = 14.dp, bottom = 36.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                item(key = "tablet_source_strip") {
                                    CompactSourceStrip(
                                        isExam = shownKind.isExamGrade,
                                        title = shownTitle,
                                        subtitle = shownSubtitle,
                                        updatedLabel = updatedLabel,
                                        horizontalMetadata = true,
                                    )
                                }

                                item(key = "tablet_main_body") {
                                    DistributionMainBodySection(
                                        state = state,
                                        isExamIntent = isExamIntent,
                                        activeScore = activeScore,
                                        activeScoreLabel = activeScoreLabel,
                                        gezerTarget = gezerTarget,
                                        canStepOlder = canStepOlder,
                                        contentAlpha = contentAlpha,
                                        selectedBucketIndex = selectedBucketIndex,
                                        selectedBandFilter = selectedBandFilter,
                                        isTabletLayout = true,
                                        onSelectBucket = { idx ->
                                            selectedBandFilter = null
                                            selectedBucketIndex = if (selectedBucketIndex == idx) null else idx
                                        },
                                        onSelectBand = { band ->
                                            selectedBucketIndex = null
                                            selectedBandFilter = if (selectedBandFilter == band) null else band
                                        },
                                        onRetry = onRetry,
                                        onStepOlder = { onStepTerm(-1) },
                                        onOpenTermPicker = { showTermPicker = true },
                                        onOpenGezerExam = onOpenGezerExam,
                                    )
                                }
                            }

                            // Secondary Pane (End / Left in RTL): Dedicated Multi-Year Comparison
                            LazyColumn(
                                state = secondaryListState,
                                modifier = Modifier
                                    .width(secondaryPaneWidth)
                                    .fillMaxHeight(),
                                contentPadding = PaddingValues(top = 14.dp, bottom = 36.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                item(key = "tablet_multi_year") {
                                    MultiYearComparisonCard(
                                        comparison = state.multiYearComparison,
                                        primaryCourseCode = state.primaryCourseCode,
                                        activeTerm = state.activeCatalogTerm,
                                        enrolledTerms = state.enrolledTerms,
                                        offeredTerms = state.offeredTerms,
                                        isTabletSidePane = true,
                                        onToggle = onToggleMultiYearComparison,
                                        onSelectCohort = onSelectMultiYearCohort,
                                        onSelectSeason = onSelectMultiYearSeason,
                                        onSelectMetric = onSelectMultiYearMetric,
                                        onLoadMore = onLoadMoreMultiYearTerms,
                                        onSelectTerm = { term -> onSelectTerm(term.year, term.semester) },
                                    )
                                }
                            }
                        }
                    } else {
                        // Compact & Medium (< 840dp): Single-column scrollable layout
                        LazyColumn(
                            state = bodyListState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 10.dp,
                                bottom = 56.dp,
                            ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            // Full-Width Course Identity Block (wraps cleanly, never cut off by action buttons)
                            item(key = "dist_course_header") {
                                CourseDistributionHeaderBlock(
                                    title = state.displayTitle,
                                    courseCode = state.courseCode,
                                    primaryCourseCode = state.primaryCourseCode,
                                    departmentNameHe = state.departmentNameHe,
                                    campus = state.campus,
                                )
                            }

                            // Controls Block (Term Switcher + Cohort Track + Enrolled-only Final/Exam pills)
                            item(key = "dist_controls") {
                                Column(
                                    modifier = Modifier
                                        .widthIn(max = 680.dp)
                                        .fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    TermSwitcherBar(
                                        year = state.year,
                                        semester = state.semester,
                                        isEnrolledSitting = state.isEnrolledSitting,
                                        canStepOlder = canStepOlder,
                                        canStepNewer = canStepNewer,
                                        onStepOlder = { onStepTerm(-1) },
                                        onStepNewer = { onStepTerm(1) },
                                        onOpenPicker = { showTermPicker = true },
                                    )

                                    CohortSegmentedTrack(
                                        cohorts = state.availableCohorts,
                                        selectedCohortId = state.cohort.id,
                                        onSelectCohort = onSelectCohort,
                                    )

                                    if (state.isEnrolledSitting) {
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
                                }
                            }

                            // Compact 1-Line Source & Type Strip
                            item(key = "dist_source_strip") {
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 680.dp)
                                        .fillMaxWidth(),
                                ) {
                                    CompactSourceStrip(
                                        isExam = shownKind.isExamGrade,
                                        title = shownTitle,
                                        subtitle = shownSubtitle,
                                        updatedLabel = updatedLabel,
                                        horizontalMetadata = false,
                                    )
                                }
                            }

                            // Main Distribution Body (Skeleton / Error / Unavailable / Histogram + Stats + Student Position)
                            item(key = "dist_main_body") {
                                DistributionMainBodySection(
                                    state = state,
                                    isExamIntent = isExamIntent,
                                    activeScore = activeScore,
                                    activeScoreLabel = activeScoreLabel,
                                    gezerTarget = gezerTarget,
                                    canStepOlder = canStepOlder,
                                    contentAlpha = contentAlpha,
                                    selectedBucketIndex = selectedBucketIndex,
                                    selectedBandFilter = selectedBandFilter,
                                    isTabletLayout = false,
                                    onSelectBucket = { idx ->
                                        selectedBandFilter = null
                                        selectedBucketIndex = if (selectedBucketIndex == idx) null else idx
                                    },
                                    onSelectBand = { band ->
                                        selectedBucketIndex = null
                                        selectedBandFilter = if (selectedBandFilter == band) null else band
                                    },
                                    onRetry = onRetry,
                                    onStepOlder = { onStepTerm(-1) },
                                    onOpenTermPicker = { showTermPicker = true },
                                    onOpenGezerExam = onOpenGezerExam,
                                    modifier = Modifier
                                        .widthIn(max = 680.dp)
                                        .fillMaxWidth(),
                                )
                            }

                            // On-demand Multi-Year Comparison Card (never auto-fetches until tapped)
                            item(key = "dist_multi_year") {
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 680.dp)
                                        .fillMaxWidth(),
                                ) {
                                    MultiYearComparisonCard(
                                        comparison = state.multiYearComparison,
                                        primaryCourseCode = state.primaryCourseCode,
                                        activeTerm = state.activeCatalogTerm,
                                        enrolledTerms = state.enrolledTerms,
                                        offeredTerms = state.offeredTerms,
                                        isTabletSidePane = false,
                                        onToggle = onToggleMultiYearComparison,
                                        onSelectCohort = onSelectMultiYearCohort,
                                        onSelectSeason = onSelectMultiYearSeason,
                                        onSelectMetric = onSelectMultiYearMetric,
                                        onLoadMore = onLoadMoreMultiYearTerms,
                                        onSelectTerm = { term -> onSelectTerm(term.year, term.semester) },
                                    )
                                }
                            }
                        }
                    }
                }

                if (showTermPicker) {
                    TermPickerHost(
                        useTabletDialog = useTabletTwoPane,
                        selectedYear = state.year,
                        selectedSemester = state.semester,
                        offeredTerms = state.offeredTerms,
                        enrolledTerms = state.enrolledTerms,
                        maxYear = currentMaxYear,
                        onDismiss = { showTermPicker = false },
                        onApply = { y, s ->
                            showTermPicker = false
                            onSelectTerm(y, s)
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TabletTopBarCourseIdentity(
    title: String,
    courseCode: String,
    primaryCourseCode: String,
    departmentNameHe: String?,
    campus: BguCampus,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BidiText(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = courseCode,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            if (courseCode != primaryCourseCode) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = "קוד נוכחי: $primaryCourseCode",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            if (!departmentNameHe.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    BidiText(
                        text = departmentNameHe,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            if (campus == BguCampus.EILAT) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                ) {
                    Text(
                        text = "קמפוס אילת",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CohortSegmentedTrack(
    cohorts: List<DistributionCohortOption>,
    selectedCohortId: String,
    onSelectCohort: (DistributionCohortOption) -> Unit,
    modifier: Modifier = Modifier,
    withBorder: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (withBorder) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        } else {
            null
        },
        modifier = modifier.fillMaxWidth(),
    ) {
        val scrollableCohorts = cohorts.size > 3 || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f
        if (!scrollableCohorts) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                cohorts.forEach { option ->
                    CohortSegment(
                        label = option.label,
                        selected = selectedCohortId == option.id,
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
                        selected = selectedCohortId == option.id,
                        useTertiary = option.isMidterm,
                        compactHorizontalPadding = false,
                        onClick = { onSelectCohort(option) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TabletFilterToolbar(
    state: DistributionSheetUiState,
    isExamIntent: Boolean,
    finalDisabled: Boolean,
    examDisabled: Boolean,
    canStepOlder: Boolean,
    canStepNewer: Boolean,
    useSingleRow: Boolean,
    onStepOlder: () -> Unit,
    onStepNewer: () -> Unit,
    onOpenPicker: () -> Unit,
    onSelectCohort: (DistributionCohortOption) -> Unit,
    onSelectGradeType: (DistributionGradeType) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (useSingleRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TermSwitcherBar(
                        year = state.year,
                        semester = state.semester,
                        isEnrolledSitting = state.isEnrolledSitting,
                        canStepOlder = canStepOlder,
                        canStepNewer = canStepNewer,
                        onStepOlder = onStepOlder,
                        onStepNewer = onStepNewer,
                        onOpenPicker = onOpenPicker,
                        modifier = Modifier.weight(1.05f),
                    )

                    CohortSegmentedTrack(
                        cohorts = state.availableCohorts,
                        selectedCohortId = state.cohort.id,
                        onSelectCohort = onSelectCohort,
                        withBorder = true,
                        modifier = Modifier.weight(1.15f),
                    )

                    if (state.isEnrolledSitting) {
                        TabletGradeTypeSegmentedTrack(
                            isExamIntent = isExamIntent,
                            finalDisabled = finalDisabled,
                            examDisabled = examDisabled,
                            onSelectGradeType = onSelectGradeType,
                            modifier = Modifier.weight(0.78f),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TermSwitcherBar(
                        year = state.year,
                        semester = state.semester,
                        isEnrolledSitting = state.isEnrolledSitting,
                        canStepOlder = canStepOlder,
                        canStepNewer = canStepNewer,
                        onStepOlder = onStepOlder,
                        onStepNewer = onStepNewer,
                        onOpenPicker = onOpenPicker,
                        modifier = Modifier.weight(1f),
                    )

                    CohortSegmentedTrack(
                        cohorts = state.availableCohorts,
                        selectedCohortId = state.cohort.id,
                        onSelectCohort = onSelectCohort,
                        withBorder = true,
                        modifier = Modifier.weight(1.1f),
                    )
                }

                if (state.isEnrolledSitting) {
                    TabletGradeTypeSegmentedTrack(
                        isExamIntent = isExamIntent,
                        finalDisabled = finalDisabled,
                        examDisabled = examDisabled,
                        onSelectGradeType = onSelectGradeType,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 0.75.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
    }
}

@Composable
private fun TabletGradeTypeSegmentedTrack(
    isExamIntent: Boolean,
    finalDisabled: Boolean,
    examDisabled: Boolean,
    onSelectGradeType: (DistributionGradeType) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            GradeTypePill(
                label = "ציון סופי",
                selected = !isExamIntent,
                enabled = !finalDisabled,
                useTertiary = false,
                compactInTrack = true,
                onClick = { onSelectGradeType(DistributionGradeType.FINAL) },
                modifier = Modifier.weight(1f),
            )
            GradeTypePill(
                label = "ציון בחינה",
                selected = isExamIntent,
                enabled = !examDisabled,
                useTertiary = true,
                compactInTrack = true,
                onClick = { onSelectGradeType(DistributionGradeType.EXAM) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DistributionMainBodySection(
    state: DistributionSheetUiState,
    isExamIntent: Boolean,
    activeScore: Double?,
    activeScoreLabel: String?,
    gezerTarget: com.betterbgu.app.core.database.ExamRecordEntity?,
    canStepOlder: Boolean,
    contentAlpha: Float,
    selectedBucketIndex: Int?,
    selectedBandFilter: GradeBandFilter?,
    isTabletLayout: Boolean,
    onSelectBucket: (Int) -> Unit,
    onSelectBand: (GradeBandFilter) -> Unit,
    onRetry: () -> Unit,
    onStepOlder: () -> Unit,
    onOpenTermPicker: () -> Unit,
    onOpenGezerExam: (semesterTitle: String, examId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val failColor = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    val lowColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val midColor = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val highColor = if (isDark) Color(0xFF34D399) else Color(0xFF15803D)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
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
                val yearFormat = com.betterbgu.app.ui.theme.LocalAcademicYearFormat.current
                UnavailableDistributionCard(
                    isExam = isExamIntent,
                    termLabel = formatFullTermLabelHe(state.year, state.semester, yearFormat),
                    canStepOlder = canStepOlder,
                    onStepOlder = onStepOlder,
                    onOpenTermPicker = onOpenTermPicker,
                )
            }

            state.distribution != null -> {
                val dist = state.distribution
                val highlightColor = if (dist.kind.isExamGrade) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.primary
                }
                val highlightContainerColor = if (dist.kind.isExamGrade) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                }
                val highlightOnContainerColor = if (dist.kind.isExamGrade) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                }
                val bandSummaries = remember(dist.buckets, dist.totalExaminees) {
                    GradeDistributionLayoutRules.computeBandSummaries(dist.buckets, dist.totalExaminees)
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
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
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
                            selectedBandFilter = selectedBandFilter,
                            mean = dist.mean,
                            isTabletLayout = isTabletLayout,
                            highlightColor = highlightColor,
                            highlightContainerColor = highlightContainerColor,
                            highlightOnContainerColor = highlightOnContainerColor,
                            onSelectBucket = onSelectBucket,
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
                            val selectedBandSummary = selectedBandFilter?.let { filter ->
                                bandSummaries.firstOrNull { it.filter == filter }
                            }
                            val inspectText = when {
                                inspected != null && dist.totalExaminees > 0 -> {
                                    val pct = (inspected.count * 100.0) / dist.totalExaminees.toDouble()
                                    val topCum = selectedBucketIndex?.let {
                                        GradeDistributionLayoutRules.computeTopCumulativePercent(
                                            dist.buckets,
                                            it,
                                            dist.totalExaminees,
                                        )
                                    }
                                    buildString {
                                        append("טווח ")
                                        append(Bgu4uRules.formatBucketDisplayRange(inspected.label))
                                        append(": ")
                                        append(inspected.count)
                                        append(" נבחנים (")
                                        append(String.format(Locale.US, "%.1f", pct))
                                        append("%)")
                                        if (isTabletLayout && topCum != null) {
                                            append(" · עליון ")
                                            append(String.format(Locale.US, "%.1f", topCum))
                                            append("%")
                                        }
                                    }
                                }
                                selectedBandSummary != null -> {
                                    "קבוצת ${selectedBandSummary.filter.inspectLabelHe}: ${selectedBandSummary.count} נבחנים (${String.format(Locale.US, "%.1f", selectedBandSummary.percent)}%)"
                                }
                                else -> "לחצו על עמודה לפרטי הטווח"
                            }
                            Text(
                                text = inspectText,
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

                // Student Position vs. Class Card (only when viewing student's own sitting)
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
                        border = if (isTabletLayout) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        } else {
                            null
                        },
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
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                    maxLines = 2,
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
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            text = deltaStr,
                                            style = if (isTabletLayout) {
                                                MaterialTheme.typography.titleMedium
                                            } else {
                                                MaterialTheme.typography.titleSmall
                                            },
                                            fontWeight = FontWeight.Bold,
                                            color = deltaToneColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = "מהממוצע",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = deltaToneColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (isTabletLayout && dist.mean != null) {
                                    StudentPositionScaleTrack(
                                        score = dist.studentPosition.score,
                                        mean = dist.mean,
                                        accentColor = highlightColor,
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    Spacer(modifier = Modifier.weight(1f))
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
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (state.isEnrolledSitting && activeScore == null && !state.cohort.isAll) {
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

                // Tablet Grade-Band Breakdown Card (balances primary pane, zero extra network calls)
                if (isTabletLayout && bandSummaries.isNotEmpty()) {
                    TabletGradeBandBreakdownCard(
                        bandSummaries = bandSummaries,
                        selectedBand = selectedBandFilter,
                        highlightColor = highlightColor,
                        failColor = failColor,
                        lowColor = lowColor,
                        midColor = midColor,
                        highColor = highColor,
                        onSelectBand = onSelectBand,
                        modifier = Modifier.alpha(contentAlpha),
                    )
                }
            }
        }
    }
}

@Composable
private fun StudentPositionScaleTrack(
    score: Double,
    mean: Double,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val scoreFrac = (score / 100.0).toFloat().coerceIn(0f, 1f)
    val meanFrac = (mean / 100.0).toFloat().coerceIn(0f, 1f)
    val trackBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val meanTickColor = MaterialTheme.colorScheme.onSurfaceVariant
    val dotBorderColor = MaterialTheme.colorScheme.surfaceContainerLow

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp),
            ) {
                val trackH = 7.dp.toPx()
                val cy = size.height / 2f
                val trackTop = cy - trackH / 2f
                val radius = androidx.compose.ui.geometry.CornerRadius(trackH / 2f, trackH / 2f)

                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset(0f, trackTop),
                    size = androidx.compose.ui.geometry.Size(size.width, trackH),
                    cornerRadius = radius,
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.28f),
                    topLeft = Offset(0f, trackTop),
                    size = androidx.compose.ui.geometry.Size(size.width * scoreFrac, trackH),
                    cornerRadius = radius,
                )

                val meanX = size.width * meanFrac
                drawLine(
                    color = meanTickColor,
                    start = Offset(meanX, 0f),
                    end = Offset(meanX, size.height),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )

                val dotX = (size.width * scoreFrac).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
                drawCircle(
                    color = dotBorderColor,
                    radius = 6.5.dp.toPx(),
                    center = Offset(dotX, cy),
                )
                drawCircle(
                    color = accentColor,
                    radius = 4.5.dp.toPx(),
                    center = Offset(dotX, cy),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "0",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "ממוצע ${String.format(Locale.US, "%.1f", mean)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "100",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TabletGradeBandBreakdownCard(
    bandSummaries: List<GradeBandSummaryItem>,
    selectedBand: GradeBandFilter?,
    highlightColor: Color,
    failColor: Color,
    lowColor: Color,
    midColor: Color,
    highColor: Color,
    onSelectBand: (GradeBandFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    fun colorFor(filter: GradeBandFilter): Color = when (filter) {
        GradeBandFilter.FAIL -> failColor
        GradeBandFilter.LOW -> lowColor
        GradeBandFilter.MID -> midColor
        GradeBandFilter.HIGH -> highColor
    }

    val bands = GradeBandShares(
        failPct = bandSummaries.firstOrNull { it.filter == GradeBandFilter.FAIL }?.percent ?: 0f,
        lowPct = bandSummaries.firstOrNull { it.filter == GradeBandFilter.LOW }?.percent ?: 0f,
        midPct = bandSummaries.firstOrNull { it.filter == GradeBandFilter.MID }?.percent ?: 0f,
        highPct = bandSummaries.firstOrNull { it.filter == GradeBandFilter.HIGH }?.percent ?: 0f,
    )

    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "חלוקה לפי קבוצות ציונים",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "לחצו על קבוצה להדגשה בגרף",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            GradeBandBar(
                bands = bands,
                failColor = failColor,
                lowColor = lowColor,
                midColor = midColor,
                highColor = highColor,
                barHeight = 10.dp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                bandSummaries.forEach { item ->
                    val isSelected = selectedBand == item.filter
                    val dotColor = colorFor(item.filter)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        border = if (isSelected) BorderStroke(1.25.dp, highlightColor) else null,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) { onSelectBand(item.filter) },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(dotColor),
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = item.filter.rangeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = "${String.format(Locale.US, "%.0f", item.percent)}%",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "${item.count} נבחנים",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CourseDistributionHeaderBlock(
    title: String,
    courseCode: String,
    primaryCourseCode: String,
    departmentNameHe: String?,
    campus: BguCampus,
) {
    Column(
        modifier = Modifier
            .widthIn(max = 680.dp)
            .fillMaxWidth()
            .padding(top = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BidiText(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = courseCode,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }

            if (courseCode != primaryCourseCode) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = "קוד נוכחי: $primaryCourseCode",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }

            if (!departmentNameHe.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    BidiText(
                        text = departmentNameHe,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }

            if (campus == BguCampus.EILAT) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                ) {
                    Text(
                        text = "קמפוס אילת",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TermSwitcherBar(
    year: Int,
    semester: Int,
    isEnrolledSitting: Boolean,
    canStepOlder: Boolean,
    canStepNewer: Boolean,
    onStepOlder: () -> Unit,
    onStepNewer: () -> Unit,
    onOpenPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // In RTL layout, first child is on the right (older semester step)
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier
                .size(38.dp)
                .alpha(if (canStepOlder) 1f else 0.35f)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = canStepOlder, role = Role.Button, onClick = onStepOlder),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                    contentDescription = "סמסטר קודם",
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 38.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onOpenPicker),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    val yearFormat = com.betterbgu.app.ui.theme.LocalAcademicYearFormat.current
                    Text(
                        text = formatFullTermLabelHe(year, semester, yearFormat),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isEnrolledSitting) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = "שלך",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = "בחר שנה וסמסטר",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier
                .size(38.dp)
                .alpha(if (canStepNewer) 1f else 0.35f)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = canStepNewer, role = Role.Button, onClick = onStepNewer),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = "סמסטר הבא",
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MultiYearComparisonCard(
    comparison: MultiYearComparisonUiState,
    primaryCourseCode: String,
    activeTerm: BguCatalogTerm,
    enrolledTerms: List<BguCatalogTerm>,
    offeredTerms: List<BguCatalogTerm> = emptyList(),
    isTabletSidePane: Boolean = false,
    onToggle: () -> Unit,
    onSelectCohort: (Bgu4uDistributionTerm) -> Unit,
    onSelectSeason: (Int?) -> Unit,
    onSelectMetric: (MultiYearTrendMetric) -> Unit,
    onLoadMore: () -> Unit,
    onSelectTerm: (BguCatalogTerm) -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val failColor = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    val lowColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val midColor = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val highColor = if (isDark) Color(0xFF34D399) else Color(0xFF15803D)

    val loadedRows = remember(comparison.rows) {
        comparison.rows.filter { !it.isLoading && !it.isUnavailable && (it.mean != null || it.buckets.isNotEmpty()) }
    }
    val completedCount = remember(comparison.rows) {
        comparison.rows.count { !it.isLoading }
    }

    val collapsedSubtitle = remember(comparison.selectedSeason, comparison.availableSeasons, offeredTerms.size, isTabletSidePane) {
        when {
            isTabletSidePane && offeredTerms.isNotEmpty() -> {
                val minY = offeredTerms.lastOrNull()?.year
                val maxY = offeredTerms.firstOrNull()?.year
                if (minY != null && maxY != null && minY != maxY) {
                    "${offeredTerms.size} סמסטרים בקטלוג ($minY–$maxY) · טעינה לפי דרישה"
                } else {
                    "${offeredTerms.size} סמסטרים בקטלוג · טעינה לפי דרישה"
                }
            }
            comparison.selectedSeason != null ->
                "השוואת ${Bgu4uRules.formatSeasonLabelHe(comparison.selectedSeason)} לאורך השנים (ניתן להרחיב לכל הסמסטרים)"
            comparison.availableSeasons.size == 1 ->
                "השוואת ${Bgu4uRules.formatSeasonLabelHe(comparison.availableSeasons.first())} לאורך השנים · לחצו להשוואה"
            else ->
                "ממוצע, מגמה והתפלגות לאורך השנים · לחצו להשוואה"
        }
    }

    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "השוואה רב-שנתית",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    val subtitle = if (!comparison.isExpanded) {
                        collapsedSubtitle
                    } else {
                        val scopeText = comparison.selectedSeason?.let { Bgu4uRules.formatSeasonLabelHe(it) }
                            ?: "כל הסמסטרים"
                        "$scopeText · $completedCount מתוך ${comparison.rows.size} סמסטרים"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!isTabletSidePane || comparison.isExpanded) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (comparison.isExpanded) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button, onClick = onToggle),
                    ) {
                        Text(
                            text = if (comparison.isExpanded) "הסתר" else "השווה שנים",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (comparison.isExpanded) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            // Tablet Side-Pane Lazy Initial State (zero network calls until "השווה שנים" is tapped)
            if (isTabletSidePane && !comparison.isExpanded) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "השוואת מגמת ממוצעים, אחוז עוברים וטווחי ציונים לאורך שנים קודמות לצד ההיסטוגרמה הנוכחית. הנתונים נטענים רק בלחיצה.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Button(
                            onClick = onToggle,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.BarChart,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "השווה שנים",
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        if (offeredTerms.isNotEmpty()) {
                            HorizontalDivider(
                                thickness = 0.75.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "מעבר מהיר לסמסטרים בקטלוג (מקומי · ללא רשת):",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    val yearFormat = com.betterbgu.app.ui.theme.LocalAcademicYearFormat.current
                                    offeredTerms.take(10).forEach { term ->
                                        val isMine = enrolledTerms.contains(term)
                                        val isActive = term == activeTerm
                                        val termLabel = term.displayLabel(yearFormat)
                                        MultiYearFilterPill(
                                            label = if (isMine) "$termLabel · שלך" else termLabel,
                                            selected = isActive,
                                            useTertiaryTone = false,
                                            onClick = { onSelectTerm(term) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (comparison.isExpanded) {
                // Slim 2.5dp determinate progress bar during sequential fetches
                if (comparison.isLoading && comparison.rows.isNotEmpty()) {
                    val progress = (completedCount.toFloat() / comparison.rows.size.toFloat()).coerceIn(0.08f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                }

                // Filter controls: Cohort (כללי / מועד א' / מועד ב') + Dynamic Seasons
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            Bgu4uDistributionTerm.ALL to "כללי",
                            Bgu4uDistributionTerm.MOED_A to "מועד א'",
                            Bgu4uDistributionTerm.MOED_B to "מועד ב'",
                        ).forEach { (termOption, label) ->
                            val selected = comparison.selectedCohort == termOption
                            MultiYearFilterPill(
                                label = label,
                                selected = selected,
                                useTertiaryTone = false,
                                onClick = { onSelectCohort(termOption) },
                            )
                        }
                    }

                    if (comparison.availableSeasons.size > 1) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            comparison.availableSeasons.forEach { seasonNum ->
                                MultiYearFilterPill(
                                    label = Bgu4uRules.formatSeasonLabelHe(seasonNum),
                                    selected = comparison.selectedSeason == seasonNum,
                                    useTertiaryTone = true,
                                    onClick = { onSelectSeason(seasonNum) },
                                )
                            }
                            MultiYearFilterPill(
                                label = "כל הסמסטרים",
                                selected = comparison.selectedSeason == null,
                                useTertiaryTone = true,
                                onClick = { onSelectSeason(null) },
                            )
                        }
                    } else if (comparison.availableSeasons.size == 1) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Text(
                                text = "הקורס מוצע ב${Bgu4uRules.formatSeasonLabelHe(comparison.availableSeasons.first())} בלבד",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                // Cumulative KPI Summary Strip
                comparison.summary?.let { summary ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MultiYearKpiTile(
                            value = summary.weightedMean?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                            label = "ממוצע מצטבר",
                            extra = if (summary.minMean != null && summary.maxMean != null && summary.loadedTermCount >= 2) {
                                "${String.format(Locale.US, "%.0f", summary.minMean)}–${String.format(Locale.US, "%.0f", summary.maxMean)}"
                            } else {
                                null
                            },
                            extraColor = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f),
                        )
                        MultiYearKpiTile(
                            value = summary.combinedPassRatePercent?.let {
                                "${String.format(Locale.US, "%.0f", it)}%"
                            } ?: "—",
                            label = "עוברים",
                            extra = summary.combinedHigh90Percent?.let {
                                "90+: ${String.format(Locale.US, "%.0f", it)}%"
                            },
                            extraColor = highColor,
                            modifier = Modifier.weight(1f),
                        )
                        MultiYearKpiTile(
                            value = String.format(Locale.US, "%,d", summary.totalExaminees),
                            label = "סה\"כ נבחנים",
                            extra = "${summary.loadedTermCount} סמסטרים",
                            extraColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    summary.seasonGapInsightHe?.let { insight ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            BidiText(
                                text = insight,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }

                // Trend Metric Switcher + Interactive Trend Chart
                if (loadedRows.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MultiYearTrendMetric.entries.forEach { metric ->
                            MultiYearFilterPill(
                                label = metric.labelHe,
                                selected = comparison.selectedMetric == metric,
                                useTertiaryTone = false,
                                onClick = { onSelectMetric(metric) },
                            )
                        }
                    }

                    MultiYearTrendChart(
                        loadedRows = loadedRows,
                        metric = comparison.selectedMetric,
                        activeTerm = activeTerm,
                        enrolledTerms = enrolledTerms,
                        highColor = highColor,
                        failColor = failColor,
                        onSelectTerm = onSelectTerm,
                    )
                }

                // Grade-Band Semester Rows
                if (comparison.rows.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        comparison.rows.forEach { row ->
                            val isSelected = row.term == activeTerm
                            val isMine = enrolledTerms.contains(row.term)
                            val showLegacyCode = row.resolvedCourseCode.isNotBlank() &&
                                row.resolvedCourseCode != primaryCourseCode
                            MultiYearBandRow(
                                row = row,
                                isSelected = isSelected,
                                isMine = isMine,
                                showLegacyCode = showLegacyCode,
                                failColor = failColor,
                                lowColor = lowColor,
                                midColor = midColor,
                                highColor = highColor,
                                onClick = { onSelectTerm(row.term) },
                            )
                        }
                    }

                    // Compact 4-band color legend
                    if (loadedRows.any { it.bands != null }) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            GradeBandLegendDot("0–55", failColor)
                            GradeBandLegendDot("56–74", lowColor)
                            GradeBandLegendDot("75–89", midColor)
                            GradeBandLegendDot("90+", highColor)
                        }
                    }
                }

                // Load More Batch Button
                val remaining = (comparison.totalMatchingTerms - comparison.rows.size).coerceAtLeast(0)
                if (remaining > 0) {
                    val nextBatch = minOf(5, remaining)
                    OutlinedButton(
                        onClick = onLoadMore,
                        enabled = !comparison.isLoading,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "+ טען עוד $nextBatch סמסטרים (מתוך ${comparison.totalMatchingTerms})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiYearFilterPill(
    label: String,
    selected: Boolean,
    useTertiaryTone: Boolean,
    onClick: () -> Unit,
) {
    val bg = when {
        selected && useTertiaryTone -> MaterialTheme.colorScheme.tertiaryContainer
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val fg = when {
        selected && useTertiaryTone -> MaterialTheme.colorScheme.onTertiaryContainer
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(role = Role.Tab, onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun MultiYearKpiTile(
    value: String,
    label: String,
    extra: String?,
    extraColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!extra.isNullOrBlank()) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = extra,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = extraColor,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun MultiYearTrendChart(
    loadedRows: List<MultiYearComparisonRow>,
    metric: MultiYearTrendMetric,
    activeTerm: BguCatalogTerm,
    enrolledTerms: List<BguCatalogTerm>,
    highColor: Color,
    failColor: Color,
    onSelectTerm: (BguCatalogTerm) -> Unit,
) {
    // Chronological order (oldest left -> newest right) in LTR
    val points = remember(loadedRows, metric) {
        loadedRows.reversed().mapNotNull { row ->
            val v = when (metric) {
                MultiYearTrendMetric.MEAN -> row.mean?.toFloat()
                MultiYearTrendMetric.PASS_RATE -> row.passRatePercent?.toFloat()
                MultiYearTrendMetric.HIGH_90 -> row.bands?.highPct
                MultiYearTrendMetric.FAIL_RATE -> row.bands?.failPct
            } ?: return@mapNotNull null
            row.term to v
        }
    }
    if (points.isEmpty()) return

    val lineColor = when (metric) {
        MultiYearTrendMetric.MEAN -> MaterialTheme.colorScheme.primary
        MultiYearTrendMetric.PASS_RATE -> MaterialTheme.colorScheme.tertiary
        MultiYearTrendMetric.HIGH_90 -> highColor
        MultiYearTrendMetric.FAIL_RATE -> failColor
    }
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val activeLabelColor = MaterialTheme.colorScheme.onSurface
    val nodeStrokeColor = MaterialTheme.colorScheme.surfaceContainerLow

    val avgVal = remember(points) { points.map { it.second }.average().toFloat() }
    val minVal = remember(points, avgVal) {
        (minOf(points.minOf { it.second }, avgVal) - 5f).coerceAtLeast(0f)
    }
    val maxVal = remember(points, avgVal) {
        (maxOf(points.maxOf { it.second }, avgVal) + 5f).coerceAtMost(100f)
    }
    val span = (maxVal - minVal).coerceAtLeast(10f)
    val textMeasurer = rememberTextMeasurer()
    val yearFormat = com.betterbgu.app.ui.theme.LocalAcademicYearFormat.current

    fun formatMetricValue(v: Float): String = when (metric) {
        MultiYearTrendMetric.MEAN -> String.format(Locale.US, "%.1f", v)
        else -> "${String.format(Locale.US, "%.0f", v)}%"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(lineColor),
                    )
                    Text(
                        text = when (metric) {
                            MultiYearTrendMetric.MEAN -> "ממוצע ציונים"
                            MultiYearTrendMetric.PASS_RATE -> "אחוז עוברים"
                            MultiYearTrendMetric.HIGH_90 -> "אחוז ציוני 90+"
                            MultiYearTrendMetric.FAIL_RATE -> "אחוז נכשלים (0-55)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "ממוצע תקופה:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = formatMetricValue(avgVal),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                val fontScaleFactor = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
                val valueStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                val axisStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((142f * fontScaleFactor).dp)
                        .pointerInput(points) {
                            detectTapGestures { tapOffset ->
                                val padL = (28f * fontScaleFactor).dp.toPx()
                                val padR = 16.dp.toPx()
                                val plotW = (size.width - padL - padR).coerceAtLeast(1f)
                                val nearest = points.indices.minByOrNull { idx ->
                                    val x = if (points.size == 1) {
                                        padL + plotW / 2f
                                    } else {
                                        padL + (idx.toFloat() / (points.size - 1).toFloat()) * plotW
                                    }
                                    kotlin.math.abs(tapOffset.x - x)
                                }
                                if (nearest != null) {
                                    onSelectTerm(points[nearest].first)
                                }
                            }
                        },
                ) {
                    val maxAxisLayout = textMeasurer.measure(
                        text = String.format(Locale.US, "%.0f", maxVal),
                        style = axisStyle.copy(color = labelColor),
                    )
                    val minAxisLayout = textMeasurer.measure(
                        text = String.format(Locale.US, "%.0f", minVal),
                        style = axisStyle.copy(color = labelColor),
                    )
                    val padL = maxOf(28.dp.toPx(), maxOf(maxAxisLayout.size.width, minAxisLayout.size.width) + 6.dp.toPx())
                    val padR = 16.dp.toPx()
                    val padT = (20f * fontScaleFactor).dp.toPx()
                    val padB = (26f * fontScaleFactor).dp.toPx()
                    val plotW = (size.width - padL - padR).coerceAtLeast(1f)
                    val plotH = (size.height - padT - padB).coerceAtLeast(1f)

                    fun xFor(index: Int): Float = if (points.size == 1) {
                        padL + plotW / 2f
                    } else {
                        padL + (index.toFloat() / (points.size - 1).toFloat()) * plotW
                    }

                    fun yFor(value: Float): Float =
                        padT + ((maxVal - value) / span) * plotH

                    // Top & bottom reference gridlines + Y-axis labels
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                    drawLine(
                        color = gridColor,
                        start = Offset(padL, padT),
                        end = Offset(size.width - padR, padT),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashEffect,
                    )
                    drawLine(
                        color = gridColor,
                        start = Offset(padL, padT + plotH),
                        end = Offset(size.width - padR, padT + plotH),
                        strokeWidth = 1.dp.toPx(),
                    )

                    drawText(
                        textLayoutResult = maxAxisLayout,
                        topLeft = Offset(
                            (padL - maxAxisLayout.size.width - 4.dp.toPx()).coerceAtLeast(0f),
                            padT - maxAxisLayout.size.height / 2f,
                        ),
                    )
                    drawText(
                        textLayoutResult = minAxisLayout,
                        topLeft = Offset(
                            (padL - minAxisLayout.size.width - 4.dp.toPx()).coerceAtLeast(0f),
                            padT + plotH - minAxisLayout.size.height / 2f,
                        ),
                    )

                    // Dashed period-average line
                    val avgY = yFor(avgVal)
                    drawLine(
                        color = lineColor.copy(alpha = 0.55f),
                        start = Offset(padL, avgY),
                        end = Offset(size.width - padR, avgY),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                    )

                    val offsets = points.mapIndexed { idx, (_, v) -> Offset(xFor(idx), yFor(v)) }

                    // Area gradient + polyline when >= 2 points
                    if (offsets.size >= 2) {
                        val linePath = Path().apply {
                            moveTo(offsets.first().x, offsets.first().y)
                            for (i in 1 until offsets.size) {
                                lineTo(offsets[i].x, offsets[i].y)
                            }
                        }
                        val areaPath = Path().apply {
                            addPath(linePath)
                            lineTo(offsets.last().x, padT + plotH)
                            lineTo(offsets.first().x, padT + plotH)
                            close()
                        }
                        drawPath(
                            path = areaPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(lineColor.copy(alpha = 0.24f), lineColor.copy(alpha = 0.01f)),
                                startY = padT,
                                endY = padT + plotH,
                            ),
                        )
                        drawPath(
                            path = linePath,
                            color = lineColor,
                            style = Stroke(
                                width = 2.4.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                    }

                    // Nodes, value labels, and bottom term labels (thin out bottom labels if > 6 points)
                    val labelStep = if (points.size > 6) 2 else 1
                    points.forEachIndexed { idx, (term, value) ->
                        val pt = offsets[idx]
                        val isActive = term == activeTerm
                        val isMine = enrolledTerms.contains(term)
                        val dotColor = if (isMine) highColor else lineColor

                        if (isActive) {
                            drawCircle(
                                color = lineColor.copy(alpha = 0.22f),
                                radius = 9.dp.toPx(),
                                center = pt,
                            )
                        }
                        drawCircle(
                            color = nodeStrokeColor,
                            radius = (if (isActive) 6.dp else 5.dp).toPx(),
                            center = pt,
                        )
                        drawCircle(
                            color = dotColor,
                            radius = (if (isActive) 4.5.dp else 3.5.dp).toPx(),
                            center = pt,
                        )

                        if (points.size <= 7 || isActive || idx == 0 || idx == points.lastIndex) {
                            val valLayout = textMeasurer.measure(
                                text = formatMetricValue(value),
                                style = valueStyle.copy(
                                    color = if (isActive) activeLabelColor else labelColor,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                ),
                            )
                            val vx = (pt.x - valLayout.size.width / 2f)
                                .coerceIn(padL, (size.width - valLayout.size.width).coerceAtLeast(padL))
                            val vy = (pt.y - valLayout.size.height - 6.dp.toPx()).coerceAtLeast(0f)
                            drawText(valLayout, topLeft = Offset(vx, vy))
                        }

                        if (idx % labelStep == 0 || isActive || idx == points.lastIndex) {
                            val shortTerm = term.displayLabel(yearFormat).replace(" · ", " ")
                            val termLayout = textMeasurer.measure(
                                text = shortTerm,
                                style = axisStyle.copy(
                                    color = if (isActive) lineColor else labelColor,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                ),
                            )
                            val tx = (pt.x - termLayout.size.width / 2f)
                                .coerceIn(0f, (size.width - termLayout.size.width).coerceAtLeast(0f))
                            val ty = padT + plotH + 6.dp.toPx()
                            drawText(termLayout, topLeft = Offset(tx, ty))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiYearBandRow(
    row: MultiYearComparisonRow,
    isSelected: Boolean,
    isMine: Boolean,
    showLegacyCode: Boolean,
    failColor: Color,
    lowColor: Color,
    midColor: Color,
    highColor: Color,
    onClick: () -> Unit,
) {
    val meanTone = rememberBgu4uGradeTone(row.mean)
    val rowBg = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val rowBorder = if (isSelected) {
        BorderStroke(1.25.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = rowBg,
        border = rowBorder,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val yearFormat = com.betterbgu.app.ui.theme.LocalAcademicYearFormat.current
                    Text(
                        text = row.term.displayLabel(yearFormat),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isMine) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = highColor.copy(alpha = 0.18f),
                        ) {
                            Text(
                                text = "שלך",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = highColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                    if (showLegacyCode) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = row.resolvedCourseCode,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }

                if (row.isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.8.dp,
                    )
                } else if (row.isUnavailable) {
                    Text(
                        text = "אין נתונים",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            row.totalExaminees?.let { count ->
                                Text(
                                    text = "$count נב'",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            row.passRatePercent?.let { pass ->
                                Text(
                                    text = "${String.format(Locale.US, "%.0f", pass)}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = meanTone.container,
                            ) {
                                Text(
                                    text = row.mean?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = meanTone.content,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (row.isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            } else if (!row.isUnavailable && row.bands != null) {
                GradeBandBar(
                    bands = row.bands,
                    failColor = failColor,
                    lowColor = lowColor,
                    midColor = midColor,
                    highColor = highColor,
                )
            }
        }
    }
}

@Composable
private fun GradeBandBar(
    bands: GradeBandShares,
    failColor: Color,
    lowColor: Color,
    midColor: Color,
    highColor: Color,
    barHeight: androidx.compose.ui.unit.Dp = 7.dp,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            horizontalArrangement = Arrangement.spacedBy(1.5.dp),
        ) {
            if (bands.failPct > 0.2f) {
                Box(
                    modifier = Modifier
                        .weight(bands.failPct)
                        .fillMaxSize()
                        .background(failColor),
                )
            }
            if (bands.lowPct > 0.2f) {
                Box(
                    modifier = Modifier
                        .weight(bands.lowPct)
                        .fillMaxSize()
                        .background(lowColor),
                )
            }
            if (bands.midPct > 0.2f) {
                Box(
                    modifier = Modifier
                        .weight(bands.midPct)
                        .fillMaxSize()
                        .background(midColor),
                )
            }
            if (bands.highPct > 0.2f) {
                Box(
                    modifier = Modifier
                        .weight(bands.highPct)
                        .fillMaxSize()
                        .background(highColor),
                )
            }
        }
    }
}

@Composable
private fun GradeBandLegendDot(
    label: String,
    color: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TermPickerHost(
    useTabletDialog: Boolean,
    selectedYear: Int,
    selectedSemester: Int,
    offeredTerms: List<BguCatalogTerm>,
    enrolledTerms: List<BguCatalogTerm>,
    maxYear: Int,
    onDismiss: () -> Unit,
    onApply: (year: Int, semester: Int) -> Unit,
) {
    if (useTabletDialog) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .padding(horizontal = 24.dp, vertical = 24.dp)
                    .widthIn(max = GradeDistributionLayoutRules.TABLET_TERM_DIALOG_MAX_WIDTH_DP.dp)
                    .fillMaxWidth(),
            ) {
                TermPickerContent(
                    selectedYear = selectedYear,
                    selectedSemester = selectedSemester,
                    offeredTerms = offeredTerms,
                    enrolledTerms = enrolledTerms,
                    maxYear = maxYear,
                    onDismiss = onDismiss,
                    onApply = onApply,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    } else {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
        ) {
            TermPickerContent(
                selectedYear = selectedYear,
                selectedSemester = selectedSemester,
                offeredTerms = offeredTerms,
                enrolledTerms = enrolledTerms,
                maxYear = maxYear,
                onDismiss = onDismiss,
                onApply = onApply,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TermPickerContent(
    selectedYear: Int,
    selectedSemester: Int,
    offeredTerms: List<BguCatalogTerm>,
    enrolledTerms: List<BguCatalogTerm>,
    maxYear: Int,
    onDismiss: () -> Unit,
    onApply: (year: Int, semester: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var draftYear by remember(selectedYear) { mutableIntStateOf(selectedYear) }
    var draftSemester by remember(selectedSemester) { mutableIntStateOf(selectedSemester) }
    var showOlderYears by remember { mutableStateOf(selectedYear < 2015) }
    val yearFormat = com.betterbgu.app.ui.theme.LocalAcademicYearFormat.current

    val years = remember(maxYear, showOlderYears) {
        val minY = if (showOlderYears) 1998 else 2015
        (maxYear downTo minY).toList()
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "בחירת שנה וסמסטר",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) {
                        Text("סגור", maxLines = 1, softWrap = false)
                    }
                }

                // Known Offered Semesters (zero blind guesses)
                if (offeredTerms.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "סמסטרים שבהם הקורס הוצע",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            offeredTerms.take(18).forEach { term ->
                                val selected = term.year == draftYear && term.semester == draftSemester
                                val isMine = enrolledTerms.contains(term)
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable(role = Role.Tab) {
                                            draftYear = term.year
                                            draftSemester = term.semester
                                        },
                                ) {
                                    val termLabel = term.displayLabel(yearFormat)
                                    Text(
                                        text = if (isMine) "$termLabel · שלך" else termLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Manual Academic Year Grid (color-only pills)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "שנה אקדמית",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showOlderYears = !showOlderYears }) {
                            Text(if (showOlderYears) "הסתר שנים ישנות" else "שנים ישנות יותר (1998+)")
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        years.forEach { y ->
                            val selected = y == draftYear
                            val heb = Bgu4uRules.formatHebrewAcademicYear(y)
                            val primaryYear = if (yearFormat == com.betterbgu.app.core.settings.AcademicYearFormat.GREGORIAN) {
                                y.toString()
                            } else {
                                heb ?: y.toString()
                            }
                            val secondaryYear = if (yearFormat == com.betterbgu.app.core.settings.AcademicYearFormat.GREGORIAN) {
                                heb
                            } else {
                                if (heb != null) y.toString() else null
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(role = Role.Tab) { draftYear = y },
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = primaryYear,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    if (secondaryYear != null) {
                                        Text(
                                            text = secondaryYear,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Semester Selection (color-only pills)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "סמסטר",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(1 to "סמסטר א'", 2 to "סמסטר ב'", 3 to "קיץ").forEach { (semNum, label) ->
                            val selected = semNum == draftSemester
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(role = Role.Tab) { draftSemester = semNum },
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = { onApply(draftYear, draftSemester) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 46.dp),
                ) {
                    Text(
                        text = "טען התפלגות (${Bgu4uRules.formatSemesterLabelHe(draftYear, draftSemester, yearFormat)})",
                        fontWeight = FontWeight.Bold,
                    )
                }
        }
    }
}

@Composable
private fun CompactSourceStrip(
    isExam: Boolean,
    title: String,
    subtitle: String,
    updatedLabel: String? = null,
    horizontalMetadata: Boolean = false,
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
            if (horizontalMetadata) {
                Text(
                    text = "$title · $subtitle",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = content,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!updatedLabel.isNullOrBlank()) {
                    Text(
                        text = updatedLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.8f),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "$title · $subtitle",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = content,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!updatedLabel.isNullOrBlank()) {
                        Text(
                            text = updatedLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = content.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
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
private fun UnavailableDistributionCard(
    isExam: Boolean,
    termLabel: String,
    canStepOlder: Boolean,
    onStepOlder: () -> Unit,
    onOpenTermPicker: () -> Unit,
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
                .padding(horizontal = 20.dp, vertical = 24.dp),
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
                    "אין נתוני התפלגות רשמיים עבור $termLabel. ייתכן שהקורס לא התקיים או שטרם פורסמו ציונים."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (!isExam) {
                Spacer(modifier = Modifier.height(14.dp))
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (canStepOlder) {
                        Button(
                            onClick = onStepOlder,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("בדוק סמסטר קודם")
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenTermPicker,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("שנה שנה / סמסטר")
                    }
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
    selectedBandFilter: GradeBandFilter? = null,
    mean: Double? = null,
    isTabletLayout: Boolean = false,
    highlightColor: Color,
    highlightContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    highlightOnContainerColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    onSelectBucket: (Int) -> Unit,
) {
    val maxCount = buckets.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
    val idleBarColor = highlightColor.copy(alpha = 0.30f)
    val gridLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val maxBarHeightFloat = if (isTabletLayout) 152f else 118f
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale

    // Keep grade scale strictly LTR (0-55 on left -> 95+ on right)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
        ) {
            val totalWidth = maxWidth
            val compactBuckets = !isTabletLayout && (totalWidth < 340.dp || fontScale > 1.15f)
            val bucketTextStyle = if (compactBuckets) {
                MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp)
            } else {
                MaterialTheme.typography.labelSmall
            }
            val meanFraction = mean?.let { GradeDistributionLayoutRules.meanMarkerFraction(it) }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Dedicated top lane for Tablet Mean Callout pill (grows naturally with fontScale)
                if (isTabletLayout && mean != null && meanFraction != null) {
                    val pillWidthEstimate = (88f * fontScale.coerceIn(1f, 1.4f)).dp
                    val rawX = totalWidth * meanFraction - pillWidthEstimate / 2
                    val clampedX = rawX.coerceIn(0.dp, (totalWidth - pillWidthEstimate).coerceAtLeast(0.dp))
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = highlightContainerColor,
                            modifier = Modifier
                                .offset(x = clampedX, y = 0.dp)
                                .widthIn(min = 64.dp),
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                Text(
                                    text = "ממוצע ${String.format(Locale.US, "%.1f", mean)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = highlightOnContainerColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxWidth()) {
                    // Subtle horizontal dashed gridlines + vertical mean line behind bars only
                    if (isTabletLayout) {
                        Canvas(
                            modifier = Modifier
                                .matchParentSize()
                                .padding(top = 24.dp, bottom = 24.dp),
                        ) {
                            val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                            listOf(0f, 0.5f, 1f).forEach { frac ->
                                val y = size.height * frac
                                drawLine(
                                    color = gridLineColor,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = 1.dp.toPx(),
                                    pathEffect = dash,
                                )
                            }
                            if (meanFraction != null) {
                                val x = size.width * meanFraction
                                drawLine(
                                    color = highlightColor.copy(alpha = 0.65f),
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = 1.5.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(if (isTabletLayout) 4.dp else 2.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        buckets.forEachIndexed { idx, bucket ->
                            val isMine = idx == studentBucketIndex
                            val isSelected = idx == selectedBucketIndex
                            val isBandFocused = selectedBandFilter != null &&
                                GradeDistributionLayoutRules.bandForBucketLabel(bucket.label) == selectedBandFilter
                            val fraction = (bucket.count.toFloat() / maxCount.toFloat()).coerceIn(0f, 1f)
                            val targetHeightDp = if (bucket.count == 0) {
                                3.dp
                            } else {
                                (fraction * maxBarHeightFloat).coerceAtLeast(9f).dp
                            }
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
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(maxBarHeightFloat.dp + 24.dp),
                                    contentAlignment = Alignment.BottomCenter,
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Bottom,
                                    ) {
                                        Text(
                                            text = bucket.count.toString(),
                                            style = bucketTextStyle,
                                            fontWeight = if (isMine || isSelected || isBandFocused) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isMine) highlightColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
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
                                                        isSelected || isBandFocused -> highlightColor.copy(alpha = 0.62f)
                                                        else -> idleBarColor
                                                    },
                                                ),
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(5.dp))
                                Text(
                                    text = Bgu4uRules.formatBucketShortLabel(bucket.label),
                                    style = bucketTextStyle,
                                    fontWeight = if (isMine || isSelected || isBandFocused) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isMine || isSelected || isBandFocused) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    textAlign = TextAlign.Center,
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
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Tab, onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = if (compactHorizontalPadding) 6.dp else 12.dp, vertical = 6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) selectedFg else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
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
    compactInTrack: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = when {
        selected && useTertiary -> MaterialTheme.colorScheme.tertiaryContainer
        selected -> MaterialTheme.colorScheme.primaryContainer
        compactInTrack -> Color.Transparent
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val fg = when {
        selected && useTertiary -> MaterialTheme.colorScheme.onTertiaryContainer
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val shape = RoundedCornerShape(if (compactInTrack) 10.dp else 12.dp)
    Surface(
        shape = shape,
        color = bg,
        modifier = modifier
            .heightIn(min = if (compactInTrack) 38.dp else 40.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Tab, onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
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
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun formatFullTermLabelHe(
    year: Int,
    semester: Int,
    yearFormat: com.betterbgu.app.core.settings.AcademicYearFormat = com.betterbgu.app.core.settings.AcademicYearFormat.HEBREW,
): String {
    val semName = when (semester) {
        1 -> "סמסטר א'"
        2 -> "סמסטר ב'"
        3 -> "קיץ"
        else -> "סמסטר $semester"
    }
    return when (yearFormat) {
        com.betterbgu.app.core.settings.AcademicYearFormat.GREGORIAN -> "$year · $semName"
        com.betterbgu.app.core.settings.AcademicYearFormat.HEBREW -> {
            val heb = Bgu4uRules.formatHebrewAcademicYear(year)
            if (heb != null) "$heb · $semName ($year)" else "$semName ($year)"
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
