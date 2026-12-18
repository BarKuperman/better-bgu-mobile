package com.betterbgu.app.feature.overview

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import com.betterbgu.app.ui.theme.AppRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.feature.assignments.AssignmentCard
import com.betterbgu.app.feature.quizzes.QuizCard
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import com.betterbgu.app.ui.theme.AnimatedDetailPane
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.DetailEmptyPlaceholder
import com.betterbgu.app.ui.theme.ListDetailPane
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.StudyTab
import com.betterbgu.app.ui.theme.StudyTabs
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import com.betterbgu.app.ui.theme.formatLastUpdated
import kotlinx.coroutines.delay
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AcademicOverviewScreen(
    viewModel: AcademicOverviewViewModel,
    onNavigateBack: (() -> Unit)? = null,
    onOpenAssignment: (Long) -> Unit,
    onOpenQuiz: (Long) -> Unit,
    assignmentDetailPane: (@Composable (Long) -> Unit)? = null,
    quizDetailPane: (@Composable (Long) -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val layoutInfo = LocalWindowLayoutInfo.current
    val snackbarHostState = remember { SnackbarHostState() }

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

    val availableWidthDp = (
        layoutInfo.widthDp - if (layoutInfo.useNavigationRail) 81 else 0
    ).coerceAtLeast(0)
    val useTwoPane = layoutInfo.useTwoPane &&
        AdaptiveLayoutRules.canFitTwoPanes(availableWidthDp) &&
        assignmentDetailPane != null &&
        quizDetailPane != null
    // Encoded as "assign_<id>" or "quiz_<id>" for rememberSaveable compatibility
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }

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
    LaunchedEffect(uiState.isInitialLoading, visibleKeys) {
        selectedKey = DeadlineCalendarRules.reconcileSelection(
            selectedKey = selectedKey,
            visibleKeys = visibleKeys,
            isInitialLoading = uiState.isInitialLoading,
        )
    }

    AppSnackbarEffect(uiState.snackbarEvent, viewModel::consumeSnackbar, snackbarHostState)

    val hasExportableUpcoming = remember(uiState.dueSoon, uiState.upcoming) {
        (uiState.dueSoon + uiState.upcoming).any { it.effectiveDueMs > 0L }
    }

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
        }
    }

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Deadlines",
                        style = if (onNavigateBack == null) {
                            MaterialTheme.typography.headlineLarge
                        } else {
                            MaterialTheme.typography.titleLarge
                        },
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    if (hasExportableUpcoming) {
                        IconButton(onClick = { viewModel.exportUpcomingToCalendar(context) }) {
                            Icon(
                                imageVector = Icons.Outlined.EventAvailable,
                                contentDescription = "Export all upcoming",
                            )
                        }
                    }
                    IconButton(onClick = viewModel::refreshDeadlines) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh deadlines")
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
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!uiState.errorMessage.isNullOrBlank()) {
                        item(key = "error") {
                            ErrorBanner(message = uiState.errorMessage!!, onDismiss = viewModel::dismissError)
                        }
                    }

                    item(key = "week_strip") {
                        DeadlineWeekStripCard(
                            weekHeaderLabel = uiState.weekHeaderLabel,
                            weekDays = uiState.weekDays,
                            selectedDate = uiState.selectedDate,
                            isShiftedWeek = uiState.weekOffset != 0,
                            onPrevWeek = { viewModel.shiftWeek(-1) },
                            onNextWeek = { viewModel.shiftWeek(1) },
                            onJumpToday = viewModel::jumpToCurrentWeek,
                            onSelectDate = viewModel::selectDate,
                            onClearSelectedDate = viewModel::clearSelectedDate,
                        )
                    }

                    item(key = "meta_filter") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudyTabs {
                                DeadlineTypeFilter.entries.forEach { filter ->
                                    StudyTab(
                                        label = filter.label,
                                        selected = uiState.typeFilter == filter,
                                        onClick = { viewModel.setTypeFilter(filter) },
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (uiState.deadlinesLastSyncedMs > 0L) {
                                        "Updated ${formatLastUpdated(uiState.deadlinesLastSyncedMs)}"
                                    } else {
                                        "Pull to sync active courses"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (hasExportableUpcoming) {
                                        TextButton(onClick = { viewModel.exportUpcomingToCalendar(context) }) {
                                            Text("Export all upcoming", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                    FilterChip(
                                        selected = uiState.onlyActiveCourses,
                                        onClick = viewModel::toggleOnlyActiveCourses,
                                        label = { Text("Active") },
                                    )
                                }
                            }
                        }
                    }

                    val selectedDate = uiState.selectedDate
                    if (selectedDate != null) {
                        val dayLabel = DeadlineCalendarRules.formatDayHeader(selectedDate, uiState.today)
                        item(key = "selected_day_header") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                DeadlineSectionHeader(title = dayLabel, isError = false)
                                TextButton(onClick = viewModel::clearSelectedDate) {
                                    Text("All dates")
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
                                            text = "No deadlines on $dayLabel",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        TextButton(onClick = viewModel::clearSelectedDate) {
                                            Text("Show all dates")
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
                                        title = "Completed (${uiState.agenda.selectedDayCompleted.size})",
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
                                    .padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Assignment,
                                        contentDescription = null,
                                        modifier = Modifier.size(44.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = if (uiState.deadlinesLastSyncedMs == 0L) {
                                            "Sync to see upcoming assignments & quizzes across your courses"
                                        } else {
                                            "No active deadlines found"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Button(onClick = viewModel::refreshDeadlines) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Sync deadlines")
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
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "Completed & Graded (${uiState.completed.size})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            else -> {
                                DetailEmptyPlaceholder(
                                    icon = Icons.AutoMirrored.Outlined.Assignment,
                                    title = "Select a deadline",
                                    subtitle = "Choose an assignment or quiz from the list to view details, schedule, and review options.",
                                )
                            }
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
}

@Composable
private fun DeadlineWeekStripCard(
    weekHeaderLabel: String,
    weekDays: List<CalendarDayCell>,
    selectedDate: LocalDate?,
    isShiftedWeek: Boolean,
    onPrevWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onJumpToday: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onClearSelectedDate: () -> Unit,
) {
    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onPrevWeek) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = "Previous week",
                    )
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = weekHeaderLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = if (isShiftedWeek) {
                                Modifier.clickable(onClick = onJumpToday)
                            } else {
                                Modifier
                            },
                        )
                        if (selectedDate != null) {
                            Surface(
                                onClick = onClearSelectedDate,
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = "All dates",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                IconButton(onClick = onNextWeek) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = "Next week",
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                weekDays.forEach { day ->
                    val bgColor = when {
                        day.isSelected -> MaterialTheme.colorScheme.primary
                        day.isToday -> MaterialTheme.colorScheme.surfaceContainerHigh
                        else -> MaterialTheme.colorScheme.surfaceContainerLow
                    }
                    val fgColor = when {
                        day.isSelected -> MaterialTheme.colorScheme.onPrimary
                        day.isToday -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    val border = if (day.isToday && !day.isSelected) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                    } else {
                        null
                    }
                    val cellDescription = buildString {
                        append("${day.dayOfWeekShort} ${day.dayOfMonth}")
                        if (day.isToday) append(", today")
                        if (day.openCount > 0) append(", ${day.openCount} open")
                        if (day.completedCount > 0) append(", ${day.completedCount} completed")
                    }

                    Surface(
                        onClick = { onSelectDate(day.date) },
                        shape = RoundedCornerShape(14.dp),
                        color = bgColor,
                        border = border,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 2.dp)
                            .semantics { contentDescription = cellDescription },
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = day.dayOfWeekShort,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (day.isSelected) {
                                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Text(
                                text = day.dayOfMonth.toString(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (day.isSelected || day.isToday) FontWeight.Bold else FontWeight.Medium,
                                color = fgColor,
                            )
                            Row(
                                modifier = Modifier.height(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (day.openCount > 0) {
                                    val dotColor = when {
                                        day.isSelected -> MaterialTheme.colorScheme.onPrimary
                                        day.hasUrgent -> MaterialTheme.colorScheme.tertiary
                                        else -> MaterialTheme.colorScheme.primary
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
                                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.6f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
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
    }
}

@Composable
private fun DeadlineSectionHeader(
    title: String,
    isError: Boolean,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
    )
}

@Composable
private fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = StudyCardShape,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text("Dismiss")
            }
        }
    }
}
