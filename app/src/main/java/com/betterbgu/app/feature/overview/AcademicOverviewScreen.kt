package com.betterbgu.app.feature.overview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.feature.assignments.AssignmentCard
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.formatLastUpdated

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AcademicOverviewScreen(
    viewModel: AcademicOverviewViewModel,
    onNavigateBack: () -> Unit,
    onOpenAssignment: (Long) -> Unit,
    onOpenCourseGrades: (Long) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Deadlines & Grades", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::refreshActiveTab) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                        }
                    },
                )

                PrimaryTabRow(selectedTabIndex = uiState.selectedTab.index) {
                    Tab(
                        selected = uiState.selectedTab == AcademicOverviewTab.DEADLINES,
                        onClick = { viewModel.selectTab(AcademicOverviewTab.DEADLINES) },
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("Deadlines")
                                if (uiState.urgentDeadlinesCount > 0) {
                                    Badge {
                                        Text(
                                            if (uiState.urgentDeadlinesCount > 99) {
                                                "99+"
                                            } else {
                                                uiState.urgentDeadlinesCount.toString()
                                            },
                                        )
                                    }
                                }
                            }
                        },
                    )
                    Tab(
                        selected = uiState.selectedTab == AcademicOverviewTab.GRADES,
                        onClick = { viewModel.selectTab(AcademicOverviewTab.GRADES) },
                        text = { Text("Grades") },
                    )
                }
            }
        },
    ) { innerPadding ->
        when (uiState.selectedTab) {
            AcademicOverviewTab.DEADLINES -> DeadlinesOverviewTab(
                uiState = uiState,
                onRefresh = viewModel::refreshDeadlines,
                onToggleActiveOnly = viewModel::toggleOnlyActiveCourses,
                onToggleCompleted = viewModel::toggleShowCompleted,
                onOpenAssignment = onOpenAssignment,
                onDismissError = viewModel::dismissError,
                modifier = Modifier.padding(innerPadding),
            )
            AcademicOverviewTab.GRADES -> GradesOverviewTab(
                uiState = uiState,
                onRefresh = viewModel::refreshGrades,
                onToggleActiveOnly = viewModel::toggleOnlyActiveCourses,
                onOpenCourseGrades = onOpenCourseGrades,
                onDismissError = viewModel::dismissError,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeadlinesOverviewTab(
    uiState: AcademicOverviewUiState,
    onRefresh: () -> Unit,
    onToggleActiveOnly: () -> Unit,
    onToggleCompleted: () -> Unit,
    onOpenAssignment: (Long) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PullToRefreshBox(
        isRefreshing = uiState.isRefreshingDeadlines,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!uiState.errorMessage.isNullOrBlank()) {
                item(key = "error") {
                    ErrorBanner(message = uiState.errorMessage, onDismiss = onDismissError)
                }
            }

            item(key = "meta_filter") {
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
                        onClick = onToggleActiveOnly,
                        label = { Text("Active courses") },
                    )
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
                                    "Sync to see upcoming deadlines across your courses"
                                } else {
                                    "No assignments found"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(onClick = onRefresh) {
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
                            title = "Overdue (${uiState.overdue.size})",
                            isError = true,
                        )
                    }
                    items(uiState.overdue, key = { "overdue_${it.entity.assignId}" }) { row ->
                        AssignmentCard(
                            row = row,
                            showCourseName = true,
                            onClick = { onOpenAssignment(row.entity.assignId) },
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
                    items(uiState.dueSoon, key = { "duesoon_${it.entity.assignId}" }) { row ->
                        AssignmentCard(
                            row = row,
                            showCourseName = true,
                            onClick = { onOpenAssignment(row.entity.assignId) },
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
                    items(uiState.upcoming, key = { "upcoming_${it.entity.assignId}" }) { row ->
                        AssignmentCard(
                            row = row,
                            showCourseName = true,
                            onClick = { onOpenAssignment(row.entity.assignId) },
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
                                .clickable(onClick = onToggleCompleted),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Submitted & Graded (${uiState.completed.size})",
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
                                    contentDescription = "Toggle completed assignments",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (uiState.showCompleted) {
                        items(uiState.completed, key = { "done_${it.entity.assignId}" }) { row ->
                            AssignmentCard(
                                row = row,
                                showCourseName = true,
                                onClick = { onOpenAssignment(row.entity.assignId) },
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GradesOverviewTab(
    uiState: AcademicOverviewUiState,
    onRefresh: () -> Unit,
    onToggleActiveOnly: () -> Unit,
    onOpenCourseGrades: (Long) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PullToRefreshBox(
        isRefreshing = uiState.isRefreshingGrades,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!uiState.errorMessage.isNullOrBlank()) {
                item(key = "error_grades") {
                    ErrorBanner(message = uiState.errorMessage, onDismiss = onDismissError)
                }
            }

            item(key = "grades_meta") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (uiState.gradesLastSyncedMs > 0L) {
                            "${uiState.gradedCoursesCount}/${uiState.gradeCards.size} graded · ${formatLastUpdated(uiState.gradesLastSyncedMs)}"
                        } else {
                            "Pull to sync all course grades"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilterChip(
                        selected = uiState.onlyActiveCourses,
                        onClick = onToggleActiveOnly,
                        label = { Text("Active courses") },
                    )
                }
            }

            if (uiState.gradeCards.isEmpty() && !uiState.isRefreshingGrades) {
                item(key = "empty_grades") {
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
                                imageVector = Icons.Outlined.Grade,
                                contentDescription = null,
                                modifier = Modifier.size(44.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Sync to load your Moodle grade overview",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(onClick = onRefresh) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync grades")
                            }
                        }
                    }
                }
            } else {
                items(uiState.gradeCards, key = { it.courseId }) { card ->
                    Card(
                        onClick = { onOpenCourseGrades(card.courseId) },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                BidiText(
                                    text = card.courseName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (card.shortname.isNotBlank()) {
                                    Text(
                                        text = card.shortname,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (card.hasNumericGrade) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                            ) {
                                Text(
                                    text = card.gradeFormatted,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (card.hasNumericGrade) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }

                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = "Open course grades",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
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
