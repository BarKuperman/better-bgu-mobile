package com.betterbgu.app.feature.exams

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.exams.ExamMoedOption
import com.betterbgu.app.core.exams.GezerExamRules
import com.betterbgu.app.core.exams.SemesterGradeSummary
import com.betterbgu.app.feature.bgu4u.Bgu4uViewModel
import com.betterbgu.app.feature.bgu4u.GradeDistributionSheet
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.AppRefreshBox
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.GezerIcons
import com.betterbgu.app.ui.theme.InlineFormError
import com.betterbgu.app.ui.theme.LocalAcademicYearFormat
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.StudyTab
import com.betterbgu.app.ui.theme.StudyTabs
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import com.betterbgu.app.ui.theme.formatLastUpdated
import com.betterbgu.app.ui.theme.rememberCourseAccent
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

internal data class GradeToneColors(
    val container: Color,
    val content: Color,
)

@Composable
internal fun rememberGradeToneColors(score: Double?): GradeToneColors {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    return when {
        score == null -> GradeToneColors(
            container = scheme.surfaceContainerHigh,
            content = scheme.onSurfaceVariant,
        )
        score >= 90.0 -> if (isDark) {
            GradeToneColors(
                container = Color(0xFF15382B),
                content = Color(0xFF6EE7B7),
            )
        } else {
            GradeToneColors(
                container = Color(0xFFDCFCE7),
                content = Color(0xFF166534),
            )
        }
        score >= 75.0 -> GradeToneColors(
            container = scheme.primaryContainer,
            content = scheme.onPrimaryContainer,
        )
        score >= 60.0 -> if (isDark) {
            GradeToneColors(
                container = Color(0xFF3A2E12),
                content = Color(0xFFFCD34D),
            )
        } else {
            GradeToneColors(
                container = Color(0xFFFEF3C7),
                content = Color(0xFF92400E),
            )
        }
        else -> GradeToneColors(
            container = scheme.errorContainer,
            content = scheme.onErrorContainer,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamsScreen(
    viewModel: ExamsViewModel,
    bgu4uViewModel: Bgu4uViewModel,
    onOpenCourse: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onNavigateBack: (() -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val bgu4uState by bgu4uViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val upcomingListState = rememberLazyListState()
    val gezerListState = rememberLazyListState()
    var showExportCalendarSheet by rememberSaveable { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    AppSnackbarEffect(uiState.snackbarEvent, viewModel::consumeSnackbar, snackbarHostState)
    AppSnackbarEffect(bgu4uState.snackbarEvent, bgu4uViewModel::consumeSnackbar, snackbarHostState)

    LaunchedEffect(uiState.isInitialLoading, uiState.hasGezerId) {
        if (!uiState.isInitialLoading) {
            if (!uiState.hasGezerId) {
                viewModel.onGezerDisconnected()
                bgu4uViewModel.onDisconnected()
            }
            viewModel.onScreenVisible()
        }
    }

    LaunchedEffect(uiState.lastSyncedAtMs) {
        nowMs = System.currentTimeMillis()
        if (uiState.lastSyncedAtMs <= 0L) return@LaunchedEffect
        while (true) {
            delay(60_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nowMs = System.currentTimeMillis()
                viewModel.refreshClock()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            // Keep top bar title, actions, and tabs in English LTR to match the rest of Better BGU.
            Column(Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 76.dp)
                        .padding(start = if (onNavigateBack != null) 8.dp else 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = if (onNavigateBack != null) 4.dp else 0.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Exams",
                            style = if (onNavigateBack != null) {
                                MaterialTheme.typography.headlineSmall
                            } else {
                                MaterialTheme.typography.headlineLarge
                            },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!uiState.isInitialLoading && uiState.lastSyncedAtMs > 0L) {
                            Text(
                                text = "Updated ${formatLastUpdated(uiState.lastSyncedAtMs, nowMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (!uiState.isInitialLoading && uiState.upcomingMoedOptions.isNotEmpty()) {
                        IconButton(onClick = { showExportCalendarSheet = true }) {
                            Icon(
                                imageVector = Icons.Outlined.EventAvailable,
                                contentDescription = "Export exams to calendar",
                            )
                        }
                    }
                    if (!uiState.isInitialLoading) {
                        IconButton(
                            onClick = viewModel::refresh,
                            enabled = !uiState.isRefreshing,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh exams",
                            )
                        }
                    }
                }
                if (!uiState.isInitialLoading) {
                    Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                        StudyTabs {
                            val upcomingLabel = if (uiState.totalUpcomingCount > 0) {
                                "Upcoming (${uiState.totalUpcomingCount})"
                            } else {
                                "Upcoming"
                            }
                            StudyTab(
                                label = upcomingLabel,
                                selected = uiState.selectedTab == ExamsTab.UPCOMING,
                                onClick = { viewModel.selectTab(ExamsTab.UPCOMING) },
                            )
                            StudyTab(
                                label = "Gezer",
                                selected = uiState.selectedTab == ExamsTab.GRADES,
                                onClick = { viewModel.selectTab(ExamsTab.GRADES) },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        val windowLayout = LocalWindowLayoutInfo.current
        val availableWidthDp = windowLayout.mainTabContentWidthDp
        val gridColumns = GezerExamRules.gezerGridColumns(availableWidthDp)
        val useCompactSummary = GezerExamRules.useCompactHorizontalSummary(availableWidthDp)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            if (uiState.isInitialLoading) {
                Box(modifier = Modifier.fillMaxSize())
            } else if (uiState.selectedTab == ExamsTab.GRADES && !uiState.hasGezerId) {
                GezerIdOnboardingContent(
                    isConnecting = uiState.isConnectingId,
                    errorMessage = uiState.idInputError,
                    onInputChanged = viewModel::clearIdInputError,
                    onConnect = viewModel::connectWithId,
                )
            } else {
                AppRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = viewModel::refresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val hasNoCachedDataYet = uiState.lastSyncedAtMs == 0L &&
                        uiState.totalUpcomingCount == 0 &&
                        uiState.gradeCourseGroups.isEmpty()

                    // Render the Gezer exam schedule & grades body in natural Hebrew RTL.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        if (hasNoCachedDataYet && uiState.isRefreshing) {
                            InitialGezerSyncLoadingState()
                        } else {
                            ExamsRtlTabListContent(
                                uiState = uiState,
                                gridColumns = gridColumns,
                                useCompactSummary = useCompactSummary,
                                upcomingListState = upcomingListState,
                                gezerListState = gezerListState,
                                onScrollHandled = viewModel::consumeScrollToExam,
                                onHighlightFinished = viewModel::clearExamHighlight,
                                onDismissError = viewModel::dismissError,
                                onOpenSettings = onOpenSettings,
                                onToggleUpcomingMoed = viewModel::toggleUpcomingMoed,
                                onSelectSemester = viewModel::selectSemester,
                                onToggleShowAllMoeds = viewModel::toggleShowAllMoeds,
                                onOpenCourse = onOpenCourse,
                                onOpenDistribution = { group ->
                                    val target = group.distributionTarget ?: return@ExamsRtlTabListContent
                                    bgu4uViewModel.openDistributionFromGezerCourse(
                                        target = target,
                                        displayTitle = group.courseName,
                                        matchedCourse = group.matchedCourse,
                                        sittings = group.sittings.map { it.exam },
                                    )
                                },
                                onOpenOrDownloadPdf = { exam, forceRedownload ->
                                    viewModel.openOrDownloadPdf(context, exam, forceRedownload = forceRedownload)
                                },
                                onAddSingleToCalendar = { model ->
                                    viewModel.addSingleExamToCalendar(context, model.exam, model.scheduleDetails)
                                },
                                onRefresh = viewModel::refresh,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showExportCalendarSheet && uiState.upcomingMoedOptions.isNotEmpty()) {
        ExportExamsCalendarSheet(
            options = uiState.upcomingMoedOptions,
            upcomingExams = uiState.upcomingExams.map { it.exam },
            onDismiss = { showExportCalendarSheet = false },
            onExport = { selectedMoeds ->
                showExportCalendarSheet = false
                viewModel.exportSelectedExamsToCalendar(context, selectedMoeds)
            },
        )
    }

    bgu4uState.distributionSheet?.let { distSheet ->
        GradeDistributionSheet(
            state = distSheet,
            onDismiss = bgu4uViewModel::dismissDistribution,
            onSelectCohort = bgu4uViewModel::selectDistributionCohort,
            onSelectGradeType = bgu4uViewModel::selectDistributionGradeType,
            onSelectTerm = bgu4uViewModel::selectDistributionTerm,
            onStepTerm = bgu4uViewModel::stepDistributionTerm,
            onToggleMultiYearComparison = bgu4uViewModel::toggleMultiYearComparison,
            onSelectMultiYearCohort = bgu4uViewModel::selectMultiYearCohort,
            onSelectMultiYearSeason = bgu4uViewModel::selectMultiYearSeason,
            onSelectMultiYearMetric = bgu4uViewModel::selectMultiYearMetric,
            onLoadMoreMultiYearTerms = bgu4uViewModel::loadMoreMultiYearTerms,
            onRefresh = bgu4uViewModel::refreshDistribution,
            onRetry = bgu4uViewModel::retryDistribution,
            onOpenOfficialPdf = { bgu4uViewModel.openRegistrarDistributionPdf(context) },
            onShareImage = { bgu4uViewModel.shareDistributionImage(context) },
            onShareOfficialPdf = { bgu4uViewModel.shareRegistrarDistributionPdf(context) },
            onOpenGezerExam = { semesterTitle, examId ->
                bgu4uViewModel.dismissDistribution()
                viewModel.openGezerExamFromBgu4u(semesterTitle, examId)
            },
        )
    }
}

@Composable
private fun InitialGezerSyncLoadingState() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(24.dp),
        ) {
            CircularProgressIndicator(strokeWidth = 3.dp)
            Text(
                text = "טוען בחינות וציונים מ-BGU Gezer...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun GezerIdOnboardingContent(
    isConnecting: Boolean,
    errorMessage: String?,
    onInputChanged: () -> Unit,
    onConnect: (String) -> Unit,
    title: String = "Connect BGU Gezer Exams",
    subtitle: String = "View your upcoming exam schedule, exam & final grades across all semesters, and download scanned exam notebooks.",
    buttonLabel: String = "Connect & Load Exams",
    connectingLabel: String = "Connecting & loading exams...",
    icon: ImageVector = GezerIcons.CarrotOutlined,
) {
    var idText by rememberSaveable { mutableStateOf("") }
    val focusManager = LocalFocusManager.current

    ReadableWidthContainer(
        modifier = Modifier.fillMaxSize(),
        maxWidth = 520.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedTextField(
                value = idText,
                onValueChange = { value ->
                    if (value.length <= 16) {
                        idText = value
                        onInputChanged()
                    }
                },
                label = { Text("Israeli ID / Passport (ת.ז./דרכון)") },
                placeholder = { Text("Enter 9-digit ID or passport") },
                leadingIcon = { Icon(Icons.Outlined.Badge, contentDescription = null) },
                singleLine = true,
                enabled = !isConnecting,
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        if (idText.isNotBlank() && !isConnecting) {
                            onConnect(idText)
                        }
                    },
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            InlineFormError(message = errorMessage)

            Button(
                onClick = {
                    focusManager.clearFocus()
                    onConnect(idText)
                },
                enabled = !isConnecting && idText.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
            ) {
                if (isConnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(connectingLabel)
                } else {
                    Text(buttonLabel, fontWeight = FontWeight.SemiBold)
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Reuses your saved BGU username & password. Your ID is encrypted on-device with Android Keystore (AES-256-GCM) and can be updated or cleared anytime in Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExamsRtlTabListContent(
    uiState: ExamsUiState,
    gridColumns: Int,
    useCompactSummary: Boolean,
    upcomingListState: LazyListState,
    gezerListState: LazyListState,
    onScrollHandled: () -> Unit,
    onHighlightFinished: () -> Unit,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleUpcomingMoed: (String?) -> Unit,
    onSelectSemester: (String?) -> Unit,
    onToggleShowAllMoeds: () -> Unit,
    onOpenCourse: (Long) -> Unit,
    onOpenDistribution: (CourseGradeCardModel) -> Unit,
    onOpenOrDownloadPdf: (ExamRecordEntity, Boolean) -> Unit,
    onAddSingleToCalendar: (ExamCardModel) -> Unit,
    onRefresh: () -> Unit,
) {
    val yearFormat = LocalAcademicYearFormat.current
    val horizontalPadding = if (gridColumns > 1) 24.dp else 16.dp
    val activeListState = if (uiState.selectedTab == ExamsTab.UPCOMING) upcomingListState else gezerListState

    val semesterSections = remember(uiState.gradeCourseGroups) {
        val sections = mutableListOf<Pair<String, MutableList<CourseGradeCardModel>>>()
        for (courseGroup in uiState.gradeCourseGroups) {
            val last = sections.lastOrNull()
            if (last != null && last.first == courseGroup.semesterTitle) {
                last.second.add(courseGroup)
            } else {
                sections.add(courseGroup.semesterTitle to mutableListOf(courseGroup))
            }
        }
        sections
    }

    // Keep Upcoming anchored at the earliest month (index 0) when the top month changes
    // (e.g. initial load, sync prepending an earlier month, or changing moed filters) so
    // Compose's item-key anchoring never lands the list scrolled down on a later month.
    val firstUpcomingMonthKey = uiState.upcomingMonthGroups.firstOrNull()?.monthLabel
    LaunchedEffect(firstUpcomingMonthKey, uiState.selectedUpcomingMoeds) {
        if (firstUpcomingMonthKey != null) {
            upcomingListState.scrollToItem(0)
        }
    }

    LaunchedEffect(uiState.scrollToExamId, uiState.selectedTab, semesterSections, gridColumns) {
        val targetId = uiState.scrollToExamId ?: return@LaunchedEffect
        if (uiState.selectedTab != ExamsTab.GRADES || semesterSections.isEmpty()) return@LaunchedEffect

        var idx = 0
        if (uiState.error != null) idx++
        if (uiState.semesterTitles.isNotEmpty()) idx++
        if (uiState.semesterSummary != null) idx++
        if (uiState.semesterTitles.isNotEmpty()) idx++

        var foundIdx: Int? = null
        for ((_, sectionCourses) in semesterSections) {
            if (uiState.selectedSemesterTitle == null) idx++
            if (gridColumns <= 1) {
                for (courseGroup in sectionCourses) {
                    if (courseGroup.sittings.any { it.exam.id == targetId }) {
                        foundIdx = idx
                        break
                    }
                    idx++
                }
            } else {
                if (sectionCourses.any { g -> g.sittings.any { it.exam.id == targetId } }) {
                    foundIdx = idx
                    break
                }
                idx++
            }
            if (foundIdx != null) break
        }
        if (foundIdx != null) {
            gezerListState.animateScrollToItem(foundIdx)
        }
        onScrollHandled()
    }

    LaunchedEffect(uiState.highlightedExamId) {
        if (uiState.highlightedExamId != null) {
            delay(1_500L)
            onHighlightFinished()
        }
    }

    key(uiState.selectedTab) {
        LazyColumn(
            state = activeListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        uiState.error?.let { err ->
            item(key = "gezer_error") {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    AppErrorBanner(
                        error = err,
                        onRetry = onRefresh,
                        actionLabel = if (uiState.needsCredentialUpdate) "Update credentials" else null,
                        onAction = if (uiState.needsCredentialUpdate) onOpenSettings else null,
                        onDismiss = onDismissError,
                    )
                }
            }
        }

        when (uiState.selectedTab) {
            ExamsTab.UPCOMING -> {
                if (uiState.upcomingMoedOptions.isNotEmpty()) {
                    item(key = "upcoming_moed_filters") {
                        UpcomingMoedFilterBar(
                            totalCount = uiState.totalUpcomingCount,
                            options = uiState.upcomingMoedOptions,
                            selectedMoeds = uiState.selectedUpcomingMoeds,
                            onToggleMoed = onToggleUpcomingMoed,
                        )
                    }
                }

                if (uiState.upcomingMonthGroups.isEmpty() && !uiState.isRefreshing) {
                    item(key = "upcoming_empty") {
                        EmptyExamsState(
                            title = if (uiState.totalUpcomingCount > 0) {
                                "אין בחינות במועדים שנבחרו"
                            } else {
                                "אין בחינות קרובות משובצות"
                            },
                            subtitle = if (uiState.totalUpcomingCount > 0) {
                                "נסה לבחור מועדים נוספים או לחץ על \"הכל\"."
                            } else {
                                "תאריכי הבחינות הקרובות מ-BGU Gezer יופיעו כאן אוטומטית."
                            },
                            actionLabel = if (uiState.totalUpcomingCount > 0) "הצג הכל" else "רענן מ-BGU Gezer",
                            onAction = if (uiState.totalUpcomingCount > 0) {
                                { onToggleUpcomingMoed(null) }
                            } else {
                                onRefresh
                            },
                        )
                    }
                } else {
                    for (monthGroup in uiState.upcomingMonthGroups) {
                        item(key = "up_month_${monthGroup.monthLabel}") {
                            UpcomingMonthSection(
                                monthGroup = monthGroup,
                                todayEpochDay = uiState.todayEpochDay,
                                gridColumns = gridColumns,
                                onOpenCourse = onOpenCourse,
                                onAddSingleToCalendar = onAddSingleToCalendar,
                            )
                        }
                    }
                }
            }

            ExamsTab.GRADES -> {
                if (uiState.semesterTitles.isNotEmpty()) {
                    item(key = "semester_filters") {
                        SemesterFilterBar(
                            semesterTitles = uiState.semesterTitles,
                            selectedSemesterTitle = uiState.selectedSemesterTitle,
                            onSelectSemester = onSelectSemester,
                        )
                    }
                }

                uiState.semesterSummary?.let { summary ->
                    item(key = "semester_summary") {
                        SemesterSummaryHeroCard(
                            summary = summary,
                            compactHorizontal = useCompactSummary,
                        )
                    }
                }

                if (uiState.semesterTitles.isNotEmpty()) {
                    item(key = "grades_meta_row") {
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val courseCount = uiState.gradeCourseGroups.size
                            Text(
                                text = when (courseCount) {
                                    0 -> "אין קורסים"
                                    1 -> "קורס אחד"
                                    else -> "$courseCount קורסים"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (uiState.showAllMoeds) {
                                    "מציג מועדים ללא ציון"
                                } else {
                                    "+ הצג מועדים ללא ציון"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (uiState.showAllMoeds) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (uiState.showAllMoeds) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = onToggleShowAllMoeds)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                if (uiState.gradeCourseGroups.isEmpty() && !uiState.isRefreshing) {
                    item(key = "grades_empty") {
                        EmptyExamsState(
                            title = "אין ציוני בחינות להצגה",
                            subtitle = if (!uiState.showAllMoeds) {
                                "נסה לבחור סמסטר אחר או להפעיל \"הצג מועדים ללא ציון\"."
                            } else {
                                "משוך למטה כדי לרענן ציונים מ-BGU Gezer."
                            },
                            actionLabel = if (!uiState.showAllMoeds) "הצג מועדים ללא ציון" else "רענן מ-BGU Gezer",
                            onAction = if (!uiState.showAllMoeds) onToggleShowAllMoeds else onRefresh,
                        )
                    }
                } else {
                    semesterSections.forEachIndexed { sectionIndex, (semesterTitle, sectionCourses) ->
                        if (uiState.selectedSemesterTitle == null) {
                            item(key = "sem_hdr_${sectionIndex}_$semesterTitle") {
                                BidiText(
                                    text = GezerExamRules.formatSemesterTitle(semesterTitle, yearFormat),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
                                )
                            }
                        }

                        if (gridColumns <= 1) {
                            for (courseGroup in sectionCourses) {
                                item(key = "gr_course_${courseGroup.groupKey}") {
                                    CourseGradeCard(
                                        model = courseGroup,
                                        highlightedExamId = uiState.highlightedExamId,
                                        onOpenCourse = onOpenCourse,
                                        onOpenDistribution = { onOpenDistribution(courseGroup) },
                                        onOpenOrDownloadPdf = onOpenOrDownloadPdf,
                                    )
                                }
                            }
                        } else {
                            item(key = "gr_grid_${sectionIndex}_$semesterTitle") {
                                val balancedColumns = remember(sectionCourses, gridColumns) {
                                    GezerExamRules.distributeIntoBalancedColumns(
                                        items = sectionCourses,
                                        columnCount = gridColumns,
                                        itemWeight = { 1 + it.sittings.size },
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    balancedColumns.forEach { columnCourses ->
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            for (courseGroup in columnCourses) {
                                                CourseGradeCard(
                                                    model = courseGroup,
                                                    highlightedExamId = uiState.highlightedExamId,
                                                    onOpenCourse = onOpenCourse,
                                                    onOpenDistribution = { onOpenDistribution(courseGroup) },
                                                    onOpenOrDownloadPdf = onOpenOrDownloadPdf,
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

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
    }
}

@Composable
private fun UpcomingMoedFilterBar(
    totalCount: Int,
    options: List<ExamMoedOption>,
    selectedMoeds: Set<String>,
    onToggleMoed: (String?) -> Unit,
) {
    val isAllSelected = selectedMoeds.isEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GezerPillChip(
            label = "הכל ($totalCount)",
            selected = isAllSelected,
            onClick = { onToggleMoed(null) },
        )
        for (option in options) {
            val isSelected = option.moed in selectedMoeds
            GezerPillChip(
                label = "${GezerExamRules.formatMoedDisplay(option.moed)} (${option.count})",
                selected = isSelected,
                onClick = { onToggleMoed(option.moed) },
            )
        }
    }
}

@Composable
private fun SemesterFilterBar(
    semesterTitles: List<String>,
    selectedSemesterTitle: String?,
    onSelectSemester: (String?) -> Unit,
) {
    val yearFormat = LocalAcademicYearFormat.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (semester in semesterTitles) {
            GezerPillChip(
                label = GezerExamRules.formatShortSemesterChip(semester, yearFormat),
                selected = selectedSemesterTitle == semester,
                onClick = { onSelectSemester(semester) },
            )
        }
        GezerPillChip(
            label = "כל הסמסטרים",
            selected = selectedSemesterTitle == null,
            onClick = { onSelectSemester(null) },
        )
    }
}

@Composable
private fun GezerPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bgColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val fgColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            BidiText(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun UpcomingMonthSection(
    monthGroup: UpcomingMonthGroup,
    todayEpochDay: Long,
    gridColumns: Int,
    onOpenCourse: (Long) -> Unit,
    onAddSingleToCalendar: (ExamCardModel) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (monthGroup.monthLabel.isNotBlank()) {
            Text(
                text = monthGroup.monthLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (gridColumns <= 1) {
            Surface(
                shape = StudyCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    monthGroup.items.forEachIndexed { index, model ->
                        UpcomingExamRow(
                            model = model,
                            todayEpochDay = todayEpochDay,
                            onOpenCourse = onOpenCourse,
                            onAddSingleToCalendar = { onAddSingleToCalendar(model) },
                        )
                        if (index < monthGroup.items.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                modifier = Modifier.padding(horizontal = 14.dp),
                            )
                        }
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                monthGroup.items.chunked(gridColumns).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        rowItems.forEach { model ->
                            Surface(
                                shape = StudyCardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                                modifier = Modifier.weight(1f),
                            ) {
                                UpcomingExamRow(
                                    model = model,
                                    todayEpochDay = todayEpochDay,
                                    onOpenCourse = onOpenCourse,
                                    onAddSingleToCalendar = { onAddSingleToCalendar(model) },
                                )
                            }
                        }
                        val missing = gridColumns - rowItems.size
                        repeat(missing) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun UpcomingExamRow(
    model: ExamCardModel,
    todayEpochDay: Long,
    onOpenCourse: (Long) -> Unit,
    onAddSingleToCalendar: () -> Unit,
    showCourseTitle: Boolean = true,
) {
    val exam = model.exam
    val matchedCourse = model.matchedCourse
    val accent = rememberCourseAccent(
        hex = matchedCourse?.accentColorHex,
        courseId = matchedCourse?.id ?: exam.courseNumber.hashCode().toLong(),
    )
    val epochDay = exam.examDateEpochDay
    val isSoon = epochDay != null && (epochDay - todayEpochDay) <= 14L

    val tileBg = if (isSoon) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val tileFg = if (isSoon) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (showCourseTitle && matchedCourse != null) {
                    Modifier.clickable { onOpenCourse(matchedCourse.id) }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Compact calendar date tile on the Start (Right in RTL)
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = tileBg,
            modifier = Modifier.sizeIn(minWidth = 46.dp, minHeight = 46.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = epochDay?.let { GezerExamRules.formatDayOfMonth(it) } ?: "--",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = tileFg,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = epochDay?.let { GezerExamRules.formatHebrewShortMonth(it) } ?: "",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tileFg.copy(alpha = 0.85f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // Course title (or Moed headline when inside a course) + countdown + Mobitti time & room badges
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (showCourseTitle) {
                BidiText(
                    text = exam.courseName.ifBlank { exam.courseNumber },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val details = model.scheduleDetails
            val timeLabel = com.betterbgu.app.core.exams.MobittiExamMatchRules.formatTimeRange(details)
            val locationLabel = com.betterbgu.app.core.exams.MobittiExamMatchRules.formatLocationDisplay(details)
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = accent?.container ?: MaterialTheme.colorScheme.primaryContainer,
                ) {
                    BidiText(
                        text = GezerExamRules.formatMoedDisplay(exam.moed),
                        style = if (showCourseTitle) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                if (epochDay != null) {
                    Text(
                        text = GezerExamRules.formatHebrewCountdownLabel(epochDay, todayEpochDay),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!showCourseTitle && exam.examDateText.isNotBlank()) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = exam.examDateText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (timeLabel != null || locationLabel != null || details?.isExplicitlyUnassigned == true) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (timeLabel != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = timeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    if (locationLabel != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(13.dp),
                                )
                                BidiText(
                                    text = locationLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    } else if (details?.isExplicitlyUnassigned == true) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.75f),
                        ) {
                            BidiText(
                                text = com.betterbgu.app.core.network.mobitti.MobittiConstants.UNASSIGNED_ROOM_MARKER,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }

        // Compact 1-tap Add to Calendar icon button
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onAddSingleToCalendar),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.EventAvailable,
                    contentDescription = "הוסף ליומן",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

@Composable
private fun SemesterSummaryHeroCard(
    summary: SemesterGradeSummary,
    compactHorizontal: Boolean,
) {
    val yearFormat = LocalAcademicYearFormat.current
    val formattedSemesterTitle = GezerExamRules.formatSemesterTitle(summary.semesterTitle, yearFormat)
    val tone90 = rememberGradeToneColors(95.0)
    val tone80 = rememberGradeToneColors(85.0)
    val toneBelow = GradeToneColors(
        container = MaterialTheme.colorScheme.surfaceContainer,
        content = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (compactHorizontal) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BidiText(
                        text = formattedSemesterTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = GezerExamRules.formatSummarySubtitleHe(summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Compact grade-band pills sized naturally instead of stretching to 330dp
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GradeBandPill(
                            count = summary.count90Plus,
                            bandLabel = "90+",
                            colors = tone90,
                            modifier = Modifier.widthIn(min = 84.dp),
                        )
                        GradeBandPill(
                            count = summary.count80To89,
                            bandLabel = "80–89",
                            colors = tone80,
                            modifier = Modifier.widthIn(min = 84.dp),
                        )
                        GradeBandPill(
                            count = summary.countBelow80,
                            bandLabel = "<80",
                            colors = toneBelow,
                            modifier = Modifier.widthIn(min = 84.dp),
                        )
                    }
                }

                summary.displayAverage?.let { avg ->
                    VerticalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        modifier = Modifier.height(34.dp),
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = String.format(Locale.US, if (summary.isWeighted) "%.2f" else "%.1f", avg),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        BidiText(
                            text = formattedSemesterTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = GezerExamRules.formatSummarySubtitleHe(summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    summary.displayAverage?.let { avg ->
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = String.format(Locale.US, if (summary.isWeighted) "%.2f" else "%.1f", avg),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                // Grade distribution band pills (90+, 80-89, <80) in clean LTR numeric order
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GradeBandPill(
                            count = summary.count90Plus,
                            bandLabel = "90+",
                            colors = tone90,
                            modifier = Modifier.weight(1f),
                        )
                        GradeBandPill(
                            count = summary.count80To89,
                            bandLabel = "80–89",
                            colors = tone80,
                            modifier = Modifier.weight(1f),
                        )
                        GradeBandPill(
                            count = summary.countBelow80,
                            bandLabel = "<80",
                            colors = toneBelow,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GradeBandPill(
    count: Int,
    bandLabel: String,
    colors: GradeToneColors,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = colors.container,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = colors.content,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = " · $bandLabel",
                style = MaterialTheme.typography.labelSmall,
                color = colors.content.copy(alpha = 0.9f),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun CourseGradeCard(
    model: CourseGradeCardModel,
    highlightedExamId: String?,
    onOpenCourse: (Long) -> Unit,
    onOpenDistribution: () -> Unit,
    onOpenOrDownloadPdf: (ExamRecordEntity, Boolean) -> Unit,
) {
    val accent = rememberCourseAccent(
        hex = model.matchedCourse?.accentColorHex,
        courseId = model.matchedCourse?.id ?: model.courseNumber.hashCode().toLong(),
    )
    val stripColor = accent?.accent ?: MaterialTheme.colorScheme.primary
    val headlineTone = rememberGradeToneColors(model.headlineGradeValue)
    val hasHighlightedSitting = highlightedExamId != null &&
        model.sittings.any { it.exam.id == highlightedExamId }
    val cardBorderColor by animateColorAsState(
        targetValue = if (hasHighlightedSitting) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        },
        animationSpec = tween(durationMillis = 550),
        label = "gezerCardHighlightBorder",
    )

    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(if (hasHighlightedSitting) 1.75.dp else 1.dp, cardBorderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Draw the 4dp start accent strip via drawBehind instead of Row(height(IntrinsicSize.Min))
        // so badges, BGU4U fallback pills, and the distribution footer never clip.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val barWidthPx = 4.dp.toPx()
                    val leftX = if (layoutDirection == LayoutDirection.Rtl) size.width - barWidthPx else 0f
                    drawRect(
                        color = stripColor,
                        topLeft = Offset(leftX, 0f),
                        size = Size(barWidthPx, size.height),
                    )
                }
                .padding(start = 4.dp),
        ) {
            // Course header: course title + headline grade (+ "מ-BGU4U" pill when sourced from BGU4U)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (model.matchedCourse != null) {
                            Modifier.clickable { onOpenCourse(model.matchedCourse.id) }
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BidiText(
                        text = model.courseName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    model.credits?.takeIf { it > 0.0 }?.let { cr ->
                        Text(
                            text = "${GezerExamRules.formatCredits(cr)} נק\"ז",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!model.headlineGradeText.isNullOrBlank()) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = headlineTone.container,
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = model.headlineGradeText,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = headlineTone.content,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        if (model.isHeadlineFromBgu4u) {
                            Bgu4uSourcePill()
                        }
                    }
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            // Inline exam sitting rows
            model.sittings.forEachIndexed { index, sitting ->
                ExamSittingRow(
                    model = sitting,
                    isHighlighted = highlightedExamId != null && sitting.exam.id == highlightedExamId,
                    isCourseHeadlineFromBgu4u = model.isHeadlineFromBgu4u,
                    isSingleSitting = model.sittings.size == 1,
                    onOpenOrDownloadPdf = { forceRedownload ->
                        onOpenOrDownloadPdf(sitting.exam, forceRedownload)
                    },
                )
                if (index < model.sittings.lastIndex) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                }
            }

            if (model.canShowDistribution) {
                HorizontalDivider(
                    thickness = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button, onClick = onOpenDistribution),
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
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Bgu4uSourcePill() {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        BidiText(
            text = "מ-BGU4U",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExamSittingRow(
    model: ExamSittingModel,
    isHighlighted: Boolean,
    isCourseHeadlineFromBgu4u: Boolean,
    isSingleSitting: Boolean,
    onOpenOrDownloadPdf: (forceRedownload: Boolean) -> Unit,
) {
    val exam = model.exam
    val highlightBg by animateColorAsState(
        targetValue = if (isHighlighted) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 600),
        label = "gezerSittingHighlightBg",
    )
    val hasCachedPdf = remember(exam.localPdfPath) {
        exam.localPdfPath?.let { path ->
            val f = File(path)
            f.exists() && f.isFile && f.length() >= 5L
        } == true
    }
    val canDownloadPdf = exam.notebookStatus == ExamNotebookStatus.AVAILABLE && !exam.scanInputName.isNullOrBlank()
    val shortPublished = remember(exam.publishedAtText) {
        GezerExamRules.formatShortPublishedAt(exam.publishedAtText)
    }
    val isGraded = exam.gradeStatus == ExamGradeStatus.GRADED
    val examScoreText = exam.examGradeText?.takeIf { it.isNotBlank() }
    val finalScoreText = exam.finalGradeText?.takeIf { it.isNotBlank() }
    val hasGezerDisplayedGrade = isGraded && (examScoreText != null || finalScoreText != null)
    val bgu4uFallbackScoreText = if (!hasGezerDisplayedGrade) {
        model.bgu4uFallbackGradeText?.takeIf { it.isNotBlank() }
    } else {
        null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(highlightBg)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Start (Right in RTL): Moed + exam date + publish timestamp / status
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                BidiText(
                    text = GezerExamRules.formatMoedDisplay(exam.moed),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (exam.examDateText.isNotBlank()) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = exam.examDateText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            if (shortPublished.isNotBlank()) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "פורסם",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = shortPublished,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            val secondaryNote = when {
                bgu4uFallbackScoreText != null -> null
                !hasGezerDisplayedGrade && isCourseHeadlineFromBgu4u &&
                    (isSingleSitting || exam.examDateText.trim() == "עבודה") -> "ציון סופי דווח ב-BGU4U"
                !isGraded && exam.gradeStatus == ExamGradeStatus.NOT_REPORTED -> "לא דווח ציון"
                exam.notebookStatus == ExamNotebookStatus.LECTURER_VIEWING -> exam.notebookStatusText
                else -> null
            }
            if (!secondaryNote.isNullOrBlank()) {
                BidiText(
                    text = secondaryNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Exam grade + Final grade (or BGU4U fallback grade explicitly labeled "מ-BGU4U")
        if (hasGezerDisplayedGrade) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                if (examScoreText != null) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = examScoreText,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (finalScoreText != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "סופי",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = finalScoreText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        } else if (bgu4uFallbackScoreText != null) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "סופי",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = bgu4uFallbackScoreText,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Bgu4uSourcePill()
            }
        }

        // Icon-only PDF button (no "מחברת" text label)
        if (canDownloadPdf) {
            val btnBg = if (hasCachedPdf) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
            val btnFg = if (hasCachedPdf) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = btnBg,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .combinedClickable(
                        enabled = !model.isDownloadingPdf,
                        role = Role.Button,
                        onClick = { onOpenOrDownloadPdf(false) },
                        onLongClick = if (hasCachedPdf) {
                            { onOpenOrDownloadPdf(true) }
                        } else {
                            null
                        },
                        onLongClickLabel = if (hasCachedPdf) "הורד מחברת מחדש" else null,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (model.isDownloadingPdf) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = btnFg,
                        )
                    } else {
                        Icon(
                            imageVector = if (hasCachedPdf) {
                                Icons.Outlined.PictureAsPdf
                            } else {
                                Icons.Outlined.Download
                            },
                            contentDescription = if (hasCachedPdf) {
                                "פתח מחברת בחינה"
                            } else {
                                "הורד מחברת בחינה"
                            },
                            tint = btnFg,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyExamsState(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = GezerIcons.CarrotOutlined,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onAction) {
            Text(actionLabel)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ExportExamsCalendarSheet(
    options: List<ExamMoedOption>,
    upcomingExams: List<ExamRecordEntity>,
    onDismiss: () -> Unit,
    onExport: (Set<String>) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedMoeds by remember(options) {
        mutableStateOf(GezerExamRules.defaultSelectedMoeds(options))
    }
    val selectedCount = remember(upcomingExams, selectedMoeds) {
        GezerExamRules.filterUpcomingBySelectedMoeds(upcomingExams, selectedMoeds).size
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Export Exams to Calendar",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Choose which exam types to include as all-day calendar events (.ics). Unscheduled and past exams are excluded automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(
                    onClick = { selectedMoeds = GezerExamRules.defaultSelectedMoeds(options) },
                ) {
                    Text("Moed א' & Quizzes")
                }
                TextButton(
                    onClick = { selectedMoeds = options.map { it.moed }.toSet() },
                ) {
                    Text("Select all")
                }
                if (selectedMoeds.isNotEmpty()) {
                    TextButton(onClick = { selectedMoeds = emptySet() }) {
                        Text("Clear")
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                for (option in options) {
                    val isSelected = option.moed in selectedMoeds
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedMoeds = if (isSelected) {
                                selectedMoeds - option.moed
                            } else {
                                selectedMoeds + option.moed
                            }
                        },
                        label = {
                            BidiText(
                                text = "${GezerExamRules.formatMoedDisplay(option.moed)} (${option.count})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }

            Button(
                onClick = { onExport(selectedMoeds) },
                enabled = selectedCount > 0,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Icon(Icons.Outlined.EventAvailable, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (selectedCount == 1) {
                        "Export 1 exam (.ics)"
                    } else {
                        "Export $selectedCount exams (.ics)"
                    },
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
