package com.betterbgu.app.feature.overview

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Assignment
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import com.betterbgu.app.ui.theme.formatLastUpdated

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
    val layoutInfo = LocalWindowLayoutInfo.current
    val snackbarHostState = remember { SnackbarHostState() }
    val useTwoPane = layoutInfo.useTwoPane && assignmentDetailPane != null && quizDetailPane != null
    // Encoded as "assign:<id>" or "quiz:<id>" for rememberSaveable compatibility
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }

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
                                contentDescription = "Export all upcoming deadlines to calendar",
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
            PullToRefreshBox(
                isRefreshing = uiState.isRefreshingDeadlines,
                onRefresh = viewModel::refreshDeadlines,
                modifier = Modifier.fillMaxSize(),
            ) {
                if (uiState.isInitialLoading) {
                    Box(modifier = Modifier.fillMaxSize())
                    return@PullToRefreshBox
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!uiState.errorMessage.isNullOrBlank()) {
                        item(key = "error") {
                            ErrorBanner(message = uiState.errorMessage!!, onDismiss = viewModel::dismissError)
                        }
                    }

                    item(key = "meta_filter") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (uiState.deadlinesLastSyncedMs > 0L) {
                                        "Updated ${formatLastUpdated(uiState.deadlinesLastSyncedMs)}"
                                    } else {
                                        "Pull to sync all active courses"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FilterChip(
                                    selected = uiState.onlyActiveCourses,
                                    onClick = viewModel::toggleOnlyActiveCourses,
                                    label = { Text("Active courses") },
                                )
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(DeadlineTypeFilter.entries) { filter ->
                                    FilterChip(
                                        selected = uiState.typeFilter == filter,
                                        onClick = { viewModel.setTypeFilter(filter) },
                                        label = { Text(filter.label) },
                                    )
                                }
                            }
                        }
                    }

                    if (uiState.totalDeadlinesCount == 0 && !uiState.isRefreshingDeadlines) {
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
                        if (uiState.overdue.isNotEmpty()) {
                            item(key = "header_overdue") {
                                DeadlineSectionHeader(
                                    title = "Overdue & Closed (${uiState.overdue.size})",
                                    isError = true,
                                )
                            }
                            items(uiState.overdue, key = { "overdue_${it.stableKey}" }) { item ->
                                DeadlineItemCard(
                                    item = item,
                                    isSelected = useTwoPane && selectedKey == item.stableKey,
                                    onClick = { handleSelectItem(item) },
                                    onMuteAssignment = viewModel::muteAssignment,
                                    onMuteQuiz = viewModel::muteQuiz,
                                )
                            }
                        }

                        if (uiState.dueSoon.isNotEmpty()) {
                            item(key = "header_due_soon") {
                                DeadlineSectionHeader(
                                    title = "Due Soon (${uiState.dueSoon.size})",
                                    isError = false,
                                )
                            }
                            items(uiState.dueSoon, key = { "duesoon_${it.stableKey}" }) { item ->
                                DeadlineItemCard(
                                    item = item,
                                    isSelected = useTwoPane && selectedKey == item.stableKey,
                                    onClick = { handleSelectItem(item) },
                                    onMuteAssignment = viewModel::muteAssignment,
                                    onMuteQuiz = viewModel::muteQuiz,
                                )
                            }
                        }

                        if (uiState.upcoming.isNotEmpty()) {
                            item(key = "header_upcoming") {
                                DeadlineSectionHeader(
                                    title = "Upcoming (${uiState.upcoming.size})",
                                    isError = false,
                                )
                            }
                            items(uiState.upcoming, key = { "upcoming_${it.stableKey}" }) { item ->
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
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(onClick = viewModel::toggleShowCompleted),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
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
                listWidth = AdaptiveLayoutRules.listPaneWidthDp(layoutInfo.widthDp).dp,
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
        shape = RoundedCornerShape(12.dp),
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
