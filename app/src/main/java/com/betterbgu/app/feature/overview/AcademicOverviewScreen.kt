package com.betterbgu.app.feature.overview

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.feature.assignments.AssignmentCard
import com.betterbgu.app.feature.quizzes.QuizCard
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import com.betterbgu.app.ui.theme.AnimatedDetailPane
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.AppRefreshBox
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.DetailEmptyPlaceholder
import com.betterbgu.app.ui.theme.ListDetailPane
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import com.betterbgu.app.ui.theme.formatLastUpdated
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

private val WEEKDAY_HEADERS = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AcademicOverviewScreen(
    viewModel: AcademicOverviewViewModel,
    onOpenAssignment: (Long) -> Unit,
    onOpenQuiz: (Long) -> Unit,
    onOpenCourseGrades: (Long) -> Unit = {},
    onOpenExamsScreen: (semesterTitle: String?, examId: String?) -> Unit = { _, _ -> },
    assignmentDetailPane: (@Composable (Long) -> Unit)? = null,
    quizDetailPane: (@Composable (Long) -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val layoutInfo = LocalWindowLayoutInfo.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showExportSheet by rememberSaveable { mutableStateOf(false) }
    var phoneExamSheetKey by rememberSaveable { mutableStateOf<String?>(null) }

    // Trigger silent stale exam refresh once when Room has loaded
    LaunchedEffect(uiState.isInitialLoading) {
        if (!uiState.isInitialLoading) {
            viewModel.onScreenVisible()
        }
    }

    // Refresh clock on resume and across Asia/Jerusalem midnight so badges and Today never go stale.
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshClock()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(uiState.today) {
        val waitMs = DeadlineCalendarRules.nextMidnightDelayMs(System.currentTimeMillis())
        delay(waitMs)
        viewModel.refreshClock()
    }

    val availableWidthDp = layoutInfo.mainTabContentWidthDp
    val useTwoPane = layoutInfo.useTwoPane &&
        AdaptiveLayoutRules.canFitTwoPanes(availableWidthDp) &&
        assignmentDetailPane != null &&
        quizDetailPane != null
    // Encoded as "assign_<id>", "quiz_<id>", or "exam_<id>" for rememberSaveable compatibility
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var previousSelectedDateIso by rememberSaveable { mutableStateOf<String?>(null) }

    val visibleKeys = remember(uiState.agenda, uiState.completed, uiState.showCompleted, uiState.selectedDate) {
        buildSet {
            if (uiState.selectedDate != null) {
                uiState.agenda.selectedDayOpen.forEach { add(it.stableKey) }
                uiState.agenda.selectedDayCompleted.forEach { add(it.stableKey) }
            } else {
                uiState.agenda.overdue.forEach { add(it.stableKey) }
                uiState.agenda.datedDayGroups.forEach { group ->
                    group.items.forEach { add(it.stableKey) }
                }
                uiState.agenda.noDueDate.forEach { add(it.stableKey) }
                if (uiState.showCompleted) {
                    uiState.completed.forEach { add(it.stableKey) }
                }
            }
        }
    }

    // Reconcile tablet detail selection, and auto-select the first item of a newly chosen day.
    LaunchedEffect(uiState.isInitialLoading, uiState.selectedDate, uiState.agenda, visibleKeys, useTwoPane) {
        val previousDate = previousSelectedDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (useTwoPane) {
            selectedKey = DeadlineCalendarRules.resolveSelectionForDayChange(
                previousSelectedDate = previousDate,
                selectedDate = uiState.selectedDate,
                agenda = uiState.agenda,
                currentSelectedKey = selectedKey,
                visibleKeys = visibleKeys,
                isInitialLoading = uiState.isInitialLoading,
            )
        } else {
            selectedKey = DeadlineCalendarRules.reconcileSelection(
                selectedKey = selectedKey,
                visibleKeys = visibleKeys,
                isInitialLoading = uiState.isInitialLoading,
            )
        }
        if (!uiState.isInitialLoading) {
            previousSelectedDateIso = uiState.selectedDate?.toString()
        }
    }

    AppSnackbarEffect(uiState.snackbarEvent, viewModel::consumeSnackbar, snackbarHostState)

    val handleSelectItem: (DeadlineItemUi) -> Unit = { item ->
        when (item) {
            is DeadlineItemUi.AssignmentItem -> {
                if (useTwoPane) {
                    selectedKey = item.stableKey
                } else {
                    onOpenAssignment(item.row.entity.assignId)
                }
            }
            is DeadlineItemUi.QuizItem -> {
                if (useTwoPane) {
                    selectedKey = item.stableKey
                } else {
                    onOpenQuiz(item.row.entity.quizId)
                }
            }
            is DeadlineItemUi.ExamItem -> {
                if (useTwoPane) {
                    selectedKey = item.stableKey
                } else {
                    phoneExamSheetKey = item.stableKey
                }
            }
        }
    }

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Calendar",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!uiState.isInitialLoading && uiState.lastUpdatedMs > 0L) {
                            Text(
                                text = "Updated ${formatLastUpdated(uiState.lastUpdatedMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    if (uiState.hasExportableItems) {
                        IconButton(onClick = { showExportSheet = true }) {
                            Icon(
                                imageVector = Icons.Outlined.EventAvailable,
                                contentDescription = "Export upcoming events",
                            )
                        }
                    }
                    IconButton(onClick = viewModel::refreshDeadlines) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh calendar")
                    }
                },
            )
        },
    ) { innerPadding ->
        val listContent: @Composable () -> Unit = {
            AppRefreshBox(
                isRefreshing = uiState.isRefreshingDeadlines,
                onRefresh = viewModel::refreshDeadlines,
                modifier = Modifier.fillMaxSize(),
            ) {
                if (uiState.isInitialLoading) {
                    Box(modifier = Modifier.fillMaxSize())
                    return@AppRefreshBox
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    uiState.error?.let { err ->
                        item(key = "error") {
                            AppErrorBanner(
                                error = err,
                                onRetry = viewModel::refreshDeadlines,
                                onDismiss = viewModel::dismissError,
                            )
                        }
                    }

                    item(key = "calendar_card") {
                        CalendarMonthWeekCard(
                            viewMode = uiState.calendarViewMode,
                            today = uiState.today,
                            selectedDate = uiState.selectedDate,
                            monthOffset = uiState.monthOffset,
                            weekOffset = uiState.weekOffset,
                            openItems = uiState.calendarOpenItems,
                            completedItems = uiState.calendarCompletedItems,
                            urgentKeys = uiState.calendarUrgentKeys,
                            showNextExamJump = uiState.selectedDate == null &&
                                !uiState.isShiftedFromCurrent &&
                                !uiState.hasUpcomingExamInViewedPeriod &&
                                uiState.nextUpcomingExamDate != null,
                            onPrev = { viewModel.shiftPeriod(-1) },
                            onNext = { viewModel.shiftPeriod(1) },
                            onSetMonthOffset = viewModel::setMonthOffset,
                            onSetWeekOffset = viewModel::setWeekOffset,
                            onJumpToday = viewModel::jumpToCurrentPeriod,
                            onJumpNextExam = viewModel::jumpToNextExam,
                            onToggleViewMode = viewModel::toggleCalendarViewMode,
                            onSelectDate = viewModel::selectDate,
                            onClearSelectedDate = viewModel::clearSelectedDate,
                        )
                    }

                    item(key = "meta_filter") {
                        CalendarFilterSection(
                            typeFilter = uiState.typeFilter,
                            upcomingExamsCount = uiState.upcomingExamsCount,
                            openAssignmentsCount = uiState.openAssignmentsCount,
                            openQuizzesCount = uiState.openQuizzesCount,
                            showMoedBToggle = uiState.hasMoedBExams &&
                                (uiState.typeFilter == DeadlineTypeFilter.ALL || uiState.typeFilter == DeadlineTypeFilter.EXAMS),
                            showMoedB = uiState.showMoedB,
                            onlyActiveCourses = uiState.onlyActiveCourses,
                            statusCaption = if (uiState.selectedDate != null) {
                                "Filtered to selected day"
                            } else if (uiState.lastUpdatedMs == 0L) {
                                "Pull to sync courses & exams"
                            } else {
                                "Showing all upcoming"
                            },
                            onSelectType = viewModel::setTypeFilter,
                            onToggleMoedB = viewModel::toggleShowMoedB,
                            onToggleActiveCourses = viewModel::toggleOnlyActiveCourses,
                        )
                    }

                    val selectedDate = uiState.selectedDate
                    if (selectedDate != null) {
                        val dayLabel = DeadlineCalendarRules.formatDayHeader(selectedDate, uiState.today)
                        item(key = "selected_day_header") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DeadlineSectionHeader(
                                    title = dayLabel,
                                    isError = false,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::clearSelectedDate) {
                                    Text("All dates", maxLines = 1, softWrap = false)
                                }
                            }
                        }

                        if (uiState.agenda.selectedDayOpen.isEmpty() && uiState.agenda.selectedDayCompleted.isEmpty()) {
                            item(key = "empty_selected_day") {
                                Surface(
                                    shape = StudyCardShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 28.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "No events on $dayLabel",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        TextButton(onClick = viewModel::clearSelectedDate) {
                                            Text("Show all dates", maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        } else {
                            items(uiState.agenda.selectedDayOpen, key = { "day_open_${it.stableKey}" }) { item ->
                                DeadlineItemCard(
                                    item = item,
                                    isSelected = useTwoPane && selectedKey == item.stableKey,
                                    onClick = { handleSelectItem(item) },
                                    onMuteAssignment = viewModel::muteAssignment,
                                    onMuteQuiz = viewModel::muteQuiz,
                                )
                            }
                            if (uiState.agenda.selectedDayCompleted.isNotEmpty()) {
                                item(key = "selected_day_done_header") {
                                    DeadlineSectionHeader(
                                        title = "Completed & Past (${uiState.agenda.selectedDayCompleted.size})",
                                        isError = false,
                                    )
                                }
                                items(uiState.agenda.selectedDayCompleted, key = { "day_done_${it.stableKey}" }) { item ->
                                    DeadlineItemCard(
                                        item = item,
                                        isSelected = useTwoPane && selectedKey == item.stableKey,
                                        onClick = { handleSelectItem(item) },
                                        onMuteAssignment = null,
                                        onMuteQuiz = null,
                                    )
                                }
                            }
                        }
                    } else if (uiState.totalDeadlinesCount == 0 && !uiState.isRefreshingDeadlines) {
                        item(key = "empty_deadlines") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 44.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CalendarMonth,
                                        contentDescription = null,
                                        modifier = Modifier.size(44.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = if (uiState.lastUpdatedMs == 0L) {
                                            "Sync to see upcoming exams, tasks & quizzes"
                                        } else {
                                            "No upcoming events found"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                    Button(onClick = viewModel::refreshDeadlines) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Sync calendar")
                                    }
                                }
                            }
                        }
                    } else {
                        if (uiState.agenda.overdue.isNotEmpty()) {
                            item(key = "header_overdue") {
                                DeadlineSectionHeader(
                                    title = "Overdue & Closed (${uiState.agenda.overdue.size})",
                                    isError = true,
                                )
                            }
                            items(uiState.agenda.overdue, key = { "overdue_${it.stableKey}" }) { item ->
                                DeadlineItemCard(
                                    item = item,
                                    isSelected = useTwoPane && selectedKey == item.stableKey,
                                    onClick = { handleSelectItem(item) },
                                    onMuteAssignment = viewModel::muteAssignment,
                                    onMuteQuiz = viewModel::muteQuiz,
                                )
                            }
                        }

                        uiState.agenda.datedDayGroups.forEach { group ->
                            item(key = "header_day_${group.date}") {
                                DeadlineSectionHeader(
                                    title = "${group.label} (${group.items.size})",
                                    isError = false,
                                )
                            }
                            items(group.items, key = { "day_${group.date}_${it.stableKey}" }) { item ->
                                DeadlineItemCard(
                                    item = item,
                                    isSelected = useTwoPane && selectedKey == item.stableKey,
                                    onClick = { handleSelectItem(item) },
                                    onMuteAssignment = viewModel::muteAssignment,
                                    onMuteQuiz = viewModel::muteQuiz,
                                )
                            }
                        }

                        if (uiState.agenda.noDueDate.isNotEmpty()) {
                            item(key = "header_no_due_date") {
                                DeadlineSectionHeader(
                                    title = "No due date (${uiState.agenda.noDueDate.size})",
                                    isError = false,
                                )
                            }
                            items(uiState.agenda.noDueDate, key = { "nodate_${it.stableKey}" }) { item ->
                                DeadlineItemCard(
                                    item = item,
                                    isSelected = useTwoPane && selectedKey == item.stableKey,
                                    onClick = { handleSelectItem(item) },
                                    onMuteAssignment = viewModel::muteAssignment,
                                    onMuteQuiz = viewModel::muteQuiz,
                                )
                            }
                        }

                        if (uiState.completed.isNotEmpty()) {
                            item(key = "header_completed") {
                                Surface(
                                    shape = StudyCardShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(onClick = viewModel::toggleShowCompleted),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "Completed & Graded (${uiState.completed.size})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Icon(
                                            imageVector = if (uiState.showCompleted) {
                                                Icons.Outlined.ExpandLess
                                            } else {
                                                Icons.Outlined.ExpandMore
                                            },
                                            contentDescription = "Toggle completed items",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            if (uiState.showCompleted) {
                                items(uiState.completed, key = { "done_${it.stableKey}" }) { item ->
                                    DeadlineItemCard(
                                        item = item,
                                        isSelected = useTwoPane && selectedKey == item.stableKey,
                                        onClick = { handleSelectItem(item) },
                                        onMuteAssignment = null,
                                        onMuteQuiz = null,
                                    )
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }
        }

        if (useTwoPane) {
            ListDetailPane(
                listWidth = AdaptiveLayoutRules.listPaneWidthDp(availableWidthDp).dp,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
                listPane = listContent,
                detailPane = {
                    AnimatedDetailPane(targetKey = selectedKey) { activeKey ->
                        when {
                            activeKey != null && activeKey.startsWith("assign_") -> {
                                val id = activeKey.removePrefix("assign_").toLongOrNull()
                                if (id != null) assignmentDetailPane!!(id)
                            }
                            activeKey != null && activeKey.startsWith("quiz_") -> {
                                val id = activeKey.removePrefix("quiz_").toLongOrNull()
                                if (id != null) quizDetailPane!!(id)
                            }
                            activeKey != null && activeKey.startsWith("exam_") -> {
                                val examRow = uiState.examsByKey[activeKey]
                                if (examRow != null) {
                                    CalendarExamDetailContent(
                                        row = examRow,
                                        today = uiState.today,
                                        isSheet = false,
                                        onAddToCalendar = { viewModel.addSingleExamToCalendar(context, examRow) },
                                        onOpenCourse = onOpenCourseGrades,
                                        onOpenExamsScreen = {
                                            val sem = examRow.exam.semesterTitle.takeIf { it.isNotBlank() && examRow.isPast }
                                            val id = if (sem != null) examRow.exam.id else null
                                            onOpenExamsScreen(sem, id)
                                        },
                                    )
                                } else {
                                    CalendarDetailPlaceholder()
                                }
                            }
                            else -> CalendarDetailPlaceholder()
                        }
                    }
                },
            )
        } else {
            ReadableWidthContainer(
                maxWidth = 760.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                listContent()
            }
        }
    }

    // Phone Exam Detail Bottom Sheet
    val activePhoneExam = phoneExamSheetKey?.let { uiState.examsByKey[it] }
    if (!useTwoPane && activePhoneExam != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { phoneExamSheetKey = null },
            sheetState = sheetState,
        ) {
            CalendarExamDetailContent(
                row = activePhoneExam,
                today = uiState.today,
                isSheet = true,
                onAddToCalendar = {
                    phoneExamSheetKey = null
                    viewModel.addSingleExamToCalendar(context, activePhoneExam)
                },
                onOpenCourse = { courseId ->
                    phoneExamSheetKey = null
                    onOpenCourseGrades(courseId)
                },
                onOpenExamsScreen = {
                    phoneExamSheetKey = null
                    val sem = activePhoneExam.exam.semesterTitle.takeIf { it.isNotBlank() && activePhoneExam.isPast }
                    val id = if (sem != null) activePhoneExam.exam.id else null
                    onOpenExamsScreen(sem, id)
                },
            )
        }
    }

    if (showExportSheet && uiState.hasExportableItems) {
        CalendarExportSheet(
            deadlinesCount = uiState.exportableDeadlinesCount,
            examMoedOptions = uiState.exportableExamMoedOptions,
            upcomingExams = uiState.exportableUpcomingExams.map { it.first },
            onDismiss = { showExportSheet = false },
            onExport = { includeDeadlines, selectedMoeds ->
                showExportSheet = false
                viewModel.exportToCalendar(
                    activityContext = context,
                    includeDeadlines = includeDeadlines,
                    selectedExamMoeds = selectedMoeds,
                )
            },
        )
    }
}

@Composable
private fun CalendarDetailPlaceholder() {
    DetailEmptyPlaceholder(
        icon = Icons.Outlined.CalendarMonth,
        title = "Select an event",
        subtitle = "Choose an exam, task, or quiz from the calendar to view schedule, location, and details.",
    )
}

@Composable
private fun CalendarMonthWeekCard(
    viewMode: CalendarViewMode,
    today: LocalDate,
    selectedDate: LocalDate?,
    monthOffset: Int,
    weekOffset: Int,
    openItems: List<DeadlineItemUi>,
    completedItems: List<DeadlineItemUi>,
    urgentKeys: Set<String>,
    showNextExamJump: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSetMonthOffset: (Int) -> Unit,
    onSetWeekOffset: (Int) -> Unit,
    onJumpToday: () -> Unit,
    onJumpNextExam: () -> Unit,
    onToggleViewMode: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onClearSelectedDate: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val compactDayLabel = LocalDensity.current.fontScale > 1.2f

    val monthCenter = AcademicOverviewViewModel.MAX_MONTH_OFFSET
    val weekCenter = AcademicOverviewViewModel.MAX_WEEK_OFFSET
    val monthPagerState = rememberPagerState(
        initialPage = (monthCenter + monthOffset).coerceIn(0, monthCenter * 2),
        pageCount = { monthCenter * 2 + 1 },
    )
    val weekPagerState = rememberPagerState(
        initialPage = (weekCenter + weekOffset).coerceIn(0, weekCenter * 2),
        pageCount = { weekCenter * 2 + 1 },
    )

    val latestMonthOffset by rememberUpdatedState(monthOffset)
    val latestWeekOffset by rememberUpdatedState(weekOffset)

    // Report user horizontal swipes back to the ViewModel when each page settles
    LaunchedEffect(monthPagerState) {
        snapshotFlow { monthPagerState.settledPage }.collect { page ->
            val offset = page - monthCenter
            if (offset != latestMonthOffset) {
                onSetMonthOffset(offset)
            }
        }
    }
    LaunchedEffect(weekPagerState) {
        snapshotFlow { weekPagerState.settledPage }.collect { page ->
            val offset = page - weekCenter
            if (offset != latestWeekOffset) {
                onSetWeekOffset(offset)
            }
        }
    }

    // Animate or snap the pager when arrows, Today, Next exam, or outside-month day taps change offset
    LaunchedEffect(monthOffset) {
        val target = (monthCenter + monthOffset).coerceIn(0, monthCenter * 2)
        if (monthPagerState.currentPage != target && monthPagerState.targetPage != target) {
            if (abs(monthPagerState.currentPage - target) <= 2) {
                monthPagerState.animateScrollToPage(target)
            } else {
                monthPagerState.scrollToPage(target)
            }
        }
    }
    LaunchedEffect(weekOffset) {
        val target = (weekCenter + weekOffset).coerceIn(0, weekCenter * 2)
        if (weekPagerState.currentPage != target && weekPagerState.targetPage != target) {
            if (abs(weekPagerState.currentPage - target) <= 2) {
                weekPagerState.animateScrollToPage(target)
            } else {
                weekPagerState.scrollToPage(target)
            }
        }
    }

    val displayedMonthOffset = monthPagerState.currentPage - monthCenter
    val displayedWeekOffset = weekPagerState.currentPage - weekCenter
    val headerLabel = when (viewMode) {
        CalendarViewMode.MONTH -> DeadlineCalendarRules.formatMonthHeader(
            YearMonth.from(today).plusMonths(displayedMonthOffset.toLong()),
        )
        CalendarViewMode.WEEK -> DeadlineCalendarRules.formatWeekHeader(
            DeadlineCalendarRules.weekStartFor(today).plusWeeks(displayedWeekOffset.toLong()),
        )
    }
    val isShifted = when (viewMode) {
        CalendarViewMode.MONTH -> displayedMonthOffset != 0
        CalendarViewMode.WEEK -> displayedWeekOffset != 0
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Header row: < Month Year > + contextual pill + Week/Month toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    IconButton(
                        onClick = onPrev,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                            contentDescription = if (viewMode == CalendarViewMode.MONTH) "Previous month" else "Previous week",
                        )
                    }
                    Text(
                        text = headerLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (isShifted) {
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onJumpToday)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        } else {
                            Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        },
                    )
                    IconButton(
                        onClick = onNext,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = if (viewMode == CalendarViewMode.MONTH) "Next month" else "Next week",
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when {
                        selectedDate != null -> {
                            CalendarHeaderPill(
                                label = "All dates",
                                containerColor = scheme.primaryContainer,
                                contentColor = scheme.onPrimaryContainer,
                                onClick = onClearSelectedDate,
                            )
                        }
                        isShifted -> {
                            CalendarHeaderPill(
                                label = "Today",
                                containerColor = scheme.primaryContainer,
                                contentColor = scheme.onPrimaryContainer,
                                onClick = onJumpToday,
                            )
                        }
                        showNextExamJump -> {
                            CalendarHeaderPill(
                                label = "Next exam",
                                containerColor = scheme.tertiaryContainer,
                                contentColor = scheme.onTertiaryContainer,
                                onClick = onJumpNextExam,
                            )
                        }
                    }

                    CalendarHeaderPill(
                        label = if (viewMode == CalendarViewMode.MONTH) "Week" else "Month",
                        containerColor = scheme.surfaceContainer,
                        contentColor = scheme.onSurfaceVariant,
                        onClick = onToggleViewMode,
                    )
                }
            }

            // Sun–Sat weekday header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                WEEKDAY_HEADERS.forEach { dayName ->
                    Text(
                        text = if (compactDayLabel) dayName.take(1) else dayName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Horizontally swipeable Month or Week pager
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("calendar_pager")
                    .animateContentSize(),
            ) {
                when (viewMode) {
                    CalendarViewMode.MONTH -> {
                        HorizontalPager(
                            state = monthPagerState,
                            beyondViewportPageCount = 1,
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth(),
                        ) { page ->
                            val pageOffset = page - monthCenter
                            val pageMonth = remember(today, pageOffset) {
                                YearMonth.from(today).plusMonths(pageOffset.toLong())
                            }
                            val cells = remember(pageMonth, today, selectedDate, openItems, completedItems, urgentKeys) {
                                DeadlineCalendarRules.buildMonthGrid(
                                    yearMonth = pageMonth,
                                    today = today,
                                    selectedDate = selectedDate,
                                    openItems = openItems,
                                    completedItems = completedItems,
                                    urgentKeys = urgentKeys,
                                )
                            }
                            CalendarCellsGrid(
                                cells = cells,
                                onSelectDate = onSelectDate,
                            )
                        }
                    }
                    CalendarViewMode.WEEK -> {
                        HorizontalPager(
                            state = weekPagerState,
                            beyondViewportPageCount = 1,
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth(),
                        ) { page ->
                            val pageOffset = page - weekCenter
                            val pageWeekStart = remember(today, pageOffset) {
                                DeadlineCalendarRules.weekStartFor(today).plusWeeks(pageOffset.toLong())
                            }
                            val cells = remember(pageWeekStart, today, selectedDate, openItems, completedItems, urgentKeys) {
                                DeadlineCalendarRules.buildWeekStrip(
                                    weekStart = pageWeekStart,
                                    today = today,
                                    selectedDate = selectedDate,
                                    openItems = openItems,
                                    completedItems = completedItems,
                                    urgentKeys = urgentKeys,
                                )
                            }
                            CalendarCellsGrid(
                                cells = cells,
                                onSelectDate = onSelectDate,
                            )
                        }
                    }
                }
            }

            // Subtle bottom collapse handle
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleViewMode)
                    .padding(top = 2.dp, bottom = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(scheme.outlineVariant),
                )
            }
        }
    }
}

@Composable
private fun CalendarCellsGrid(
    cells: List<CalendarDayCell>,
    onSelectDate: (LocalDate) -> Unit,
) {
    val rows = remember(cells) { cells.chunked(7) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        rows.forEach { weekRow ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                weekRow.forEach { day ->
                    CalendarGridDayCell(
                        day = day,
                        onSelect = { onSelectDate(day.date) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CalendarHeaderPill(
    label: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun CalendarGridDayCell(
    day: CalendarDayCell,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val bgColor = when {
        day.isSelected -> scheme.primary
        day.isToday -> scheme.surfaceContainerHigh
        else -> scheme.surfaceContainerLow
    }
    val fgColor = when {
        day.isSelected -> scheme.onPrimary
        day.isToday -> scheme.primary
        else -> scheme.onSurface
    }
    val border = if (day.isToday && !day.isSelected) {
        BorderStroke(1.dp, scheme.primary.copy(alpha = 0.7f))
    } else {
        null
    }
    val cellDescription = buildString {
        append("${day.dayOfWeekShort} ${day.dayOfMonth}")
        if (day.isToday) append(", today")
        if (day.examMarkers.isNotEmpty()) append(", ${day.examMarkers.size} exam")
        if (day.openCount > 0) append(", ${day.openCount} open")
        if (day.completedCount > 0) append(", ${day.completedCount} completed")
    }

    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = border,
        modifier = modifier
            .heightIn(min = 44.dp)
            .alpha(if (day.isInCurrentMonth || day.isSelected) 1f else 0.38f)
            .semantics { contentDescription = cellDescription },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.5.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = day.dayOfMonth.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (day.isSelected || day.isToday) FontWeight.Bold else FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
                softWrap = false,
            )

            // Exam course-colored horizontal bars:
            // - Moed A / Midterm: thick continuous solid bar (4dp)
            // - Moed B / Special: 3 explicitly separated dp-scaled dashes with generous 3.5dp gaps
            if (day.examMarkers.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    day.examMarkers.take(2).forEach { marker ->
                        val barColor = if (day.isSelected) {
                            scheme.onPrimary
                        } else {
                            rememberCalendarExamAccentColor(
                                courseAccentColorHex = marker.courseAccentColorHex,
                                courseId = marker.courseId,
                            )
                        }
                        if (marker.isDashed) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth(0.84f)
                                    .height(3.dp),
                            ) {
                                val segmentCount = 3
                                val gapPx = 3.5.dp.toPx().coerceAtMost(size.width * 0.22f)
                                val segmentWidth = ((size.width - gapPx * (segmentCount - 1)) / segmentCount)
                                    .coerceAtLeast(2.dp.toPx())
                                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                                val dashColor = if (day.isSelected) {
                                    barColor.copy(alpha = 0.85f)
                                } else {
                                    barColor.copy(alpha = 0.78f)
                                }
                                for (idx in 0 until segmentCount) {
                                    val left = idx * (segmentWidth + gapPx)
                                    drawRoundRect(
                                        color = dashColor,
                                        topLeft = Offset(left, 0f),
                                        size = Size(segmentWidth, size.height),
                                        cornerRadius = radius,
                                    )
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.84f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(barColor),
                            )
                        }
                    }
                }
            }

            // Assignment & Quiz dots
            if (day.openCount > 0 || day.completedCount > 0) {
                Row(
                    modifier = Modifier.height(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (day.openCount > 0) {
                        val dotColor = when {
                            day.isSelected -> scheme.onPrimary
                            day.hasUrgent -> scheme.tertiary
                            else -> scheme.primary
                        }
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                    }
                    if (day.completedCount > 0) {
                        val doneDotColor = if (day.isSelected) {
                            scheme.onPrimary.copy(alpha = 0.65f)
                        } else {
                            scheme.onSurfaceVariant.copy(alpha = 0.45f)
                        }
                        Box(
                            modifier = Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(doneDotColor),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarFilterSection(
    typeFilter: DeadlineTypeFilter,
    upcomingExamsCount: Int,
    openAssignmentsCount: Int,
    openQuizzesCount: Int,
    showMoedBToggle: Boolean,
    showMoedB: Boolean,
    onlyActiveCourses: Boolean,
    statusCaption: String,
    onSelectType: (DeadlineTypeFilter) -> Unit,
    onToggleMoedB: () -> Unit,
    onToggleActiveCourses: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        // Row 1: 4 equal-width filter pills (zero horizontal clipping on narrow phones)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DeadlineTypeFilter.entries.forEach { filter ->
                val selected = typeFilter == filter
                val count = when (filter) {
                    DeadlineTypeFilter.ALL -> null
                    DeadlineTypeFilter.EXAMS -> upcomingExamsCount.takeIf { it > 0 }
                    DeadlineTypeFilter.ASSIGNMENTS -> openAssignmentsCount.takeIf { it > 0 }
                    DeadlineTypeFilter.QUIZZES -> openQuizzesCount.takeIf { it > 0 }
                }
                val label = if (count != null) "${filter.label} ($count)" else filter.label
                Surface(
                    onClick = { onSelectType(filter) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) scheme.primaryContainer else scheme.surfaceContainerLow,
                    border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Row 2: status caption + Moed B & Active toggles
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = statusCaption,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showMoedBToggle) {
                Surface(
                    onClick = onToggleMoedB,
                    shape = RoundedCornerShape(999.dp),
                    color = if (showMoedB) scheme.secondaryContainer else scheme.surfaceContainerLow,
                    border = if (showMoedB) null else BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (showMoedB) {
                            Text(
                                text = "✓",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onSecondaryContainer,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            BidiText(
                                text = "מועד ב'",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (showMoedB) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Surface(
                onClick = onToggleActiveCourses,
                shape = RoundedCornerShape(999.dp),
                color = if (onlyActiveCourses) scheme.primaryContainer else scheme.surfaceContainerLow,
                border = if (onlyActiveCourses) null else BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
            ) {
                Text(
                    text = "Active",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (onlyActiveCourses) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DeadlineItemCard(
    item: DeadlineItemUi,
    isSelected: Boolean,
    onClick: () -> Unit,
    onMuteAssignment: ((com.betterbgu.app.core.database.AssignmentEntity) -> Unit)?,
    onMuteQuiz: ((com.betterbgu.app.core.database.QuizEntity) -> Unit)?,
) {
    when (item) {
        is DeadlineItemUi.AssignmentItem -> {
            AssignmentCard(
                row = item.row,
                showCourseName = true,
                onClick = onClick,
                onToggleMute = onMuteAssignment?.let { fn -> { fn(item.row.entity) } },
                isSelected = isSelected,
            )
        }
        is DeadlineItemUi.QuizItem -> {
            QuizCard(
                row = item.row,
                showCourseName = true,
                onClick = onClick,
                onToggleMute = onMuteQuiz?.let { fn -> { fn(item.row.entity) } },
                isSelected = isSelected,
            )
        }
        is DeadlineItemUi.ExamItem -> {
            CalendarExamCard(
                row = item.row,
                isSelected = isSelected,
                onClick = onClick,
            )
        }
    }
}

@Composable
private fun DeadlineSectionHeader(
    title: String,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(top = 4.dp, bottom = 2.dp),
    )
}
