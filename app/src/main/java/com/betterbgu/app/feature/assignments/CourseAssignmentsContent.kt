package com.betterbgu.app.feature.assignments

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.AppErrorState
import com.betterbgu.app.ui.theme.AppRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.formatLastUpdated

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseAssignmentsContent(
    viewModel: CourseAssignmentsViewModel,
    onOpenAssignment: (Long) -> Unit,
    modifier: Modifier = Modifier,
    selectedAssignId: Long? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    AppRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = viewModel::refresh,
        modifier = modifier.fillMaxSize(),
    ) {
        if (uiState.isInitialLoading) {
            Box(modifier = Modifier.fillMaxSize())
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val totalAll = (uiState.counts[AssignmentFilter.ALL] ?: 0) + (uiState.counts[AssignmentFilter.MUTED] ?: 0)
                val showFullEmptyError = totalAll == 0 && !uiState.isRefreshing && uiState.error != null

                if (!showFullEmptyError) {
                    uiState.error?.let { err ->
                        item(key = "error") {
                            AppErrorBanner(
                                error = err,
                                onRetry = viewModel::refresh,
                                onDismiss = viewModel::dismissError,
                            )
                        }
                    }
                }

                item(key = "header_meta") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (uiState.lastSyncedAtMs > 0L) {
                                "Last updated: ${formatLastUpdated(uiState.lastSyncedAtMs)}"
                            } else {
                                "Pull down or tap Refresh to load assignments"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        val total = uiState.counts[AssignmentFilter.ALL] ?: 0
                        if (total > 0) {
                            Text(
                                text = "$total total",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                if (showFullEmptyError) {
                    item(key = "error_empty") {
                        AppErrorState(
                            error = uiState.error!!,
                            onRetry = viewModel::refresh,
                        )
                    }
                } else if (totalAll > 0) {
                    item(key = "filters") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val visibleFilters = AssignmentFilter.entries.filter { f ->
                                f != AssignmentFilter.MUTED || (uiState.counts[AssignmentFilter.MUTED] ?: 0) > 0 || uiState.filter == AssignmentFilter.MUTED
                            }
                            items(visibleFilters) { filter ->
                                val count = uiState.counts[filter] ?: 0
                                FilterChip(
                                    selected = uiState.filter == filter,
                                    onClick = { viewModel.setFilter(filter) },
                                    label = { Text("${filter.label} ($count)") },
                                )
                            }
                        }
                    }
                }

                if (uiState.items.isEmpty() && !uiState.isRefreshing) {
                    item(key = "empty") {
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
                                    text = if (uiState.lastSyncedAtMs == 0L) {
                                        "Assignments haven't been synced yet"
                                    } else if (uiState.filter != AssignmentFilter.ALL) {
                                        "No assignments match \"${uiState.filter.label}\""
                                    } else {
                                        "No active assignments found in this course"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(onClick = viewModel::refresh) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Refresh assignments")
                                }
                            }
                        }
                    }
                } else {
                    items(uiState.items, key = { it.entity.assignId }) { row ->
                        AssignmentCard(
                            row = row,
                            showCourseName = false,
                            onClick = { onOpenAssignment(row.entity.assignId) },
                            onToggleMute = { viewModel.toggleMute(row.entity) },
                            isSelected = selectedAssignId == row.entity.assignId,
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssignmentCard(
    row: AssignmentRowUi,
    showCourseName: Boolean,
    onClick: () -> Unit,
    onToggleMute: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
) {
    val entity = row.entity
    val (statusLabel, badgeBg, badgeFg) = if (entity.isMuted) {
        Triple(
            "Muted",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        assignmentBadgeColors(row.state)
    }
    val courseAccent = com.betterbgu.app.ui.theme.rememberCourseAccent(row.courseAccentColorHex, row.entity.courseId)

    Card(
        onClick = onClick,
        shape = com.betterbgu.app.ui.theme.StudyCardShape,
        border = if (isSelected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showCourseName && entity.courseName.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = courseAccent?.container ?: MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                ) {
                    BidiText(
                        text = entity.courseName,
                        style = MaterialTheme.typography.labelSmall,
                        color = courseAccent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BidiText(
                    text = entity.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeBg,
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeFg,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                if (onToggleMute != null) {
                    androidx.compose.material3.IconButton(
                        onClick = onToggleMute,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = if (entity.isMuted) {
                                androidx.compose.material.icons.Icons.Outlined.NotificationsActive
                            } else {
                                androidx.compose.material.icons.Icons.Outlined.NotificationsOff
                            },
                            contentDescription = if (entity.isMuted) "Unmute assignment" else "Mute assignment",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val countdownColor = when (row.state) {
                    AssignmentDisplayState.OVERDUE -> MaterialTheme.colorScheme.error
                    AssignmentDisplayState.DUE_SOON -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val countdownWeight = if (row.state == AssignmentDisplayState.DUE_SOON || row.state == AssignmentDisplayState.OVERDUE) {
                    FontWeight.SemiBold
                } else {
                    FontWeight.Normal
                }
                Text(
                    text = buildAnnotatedString {
                        append(row.dueText)
                        if (entity.effectiveDueDateMs > 0L) {
                            append(" · ")
                            withStyle(SpanStyle(color = countdownColor, fontWeight = countdownWeight)) {
                                append(row.countdownText)
                            }
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }

            val hasMetaPills = (entity.gradeForDisplay.isNotBlank() && entity.gradeForDisplay != "-") ||
                entity.isTeamSubmission ||
                row.extensionText != null ||
                row.hasIntroAttachments
            if (hasMetaPills) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (entity.gradeForDisplay.isNotBlank() && entity.gradeForDisplay != "-") {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            BidiText(
                                text = "Grade: ${entity.gradeForDisplay}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (entity.isTeamSubmission) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Outlined.Groups, contentDescription = null, modifier = Modifier.size(13.dp))
                                Text("Group", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    if (row.extensionText != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(13.dp))
                                Text(
                                    text = "Extended",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                    if (row.hasIntroAttachments) {
                        Icon(
                            imageVector = Icons.Outlined.AttachFile,
                            contentDescription = "Has attachments",
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun assignmentBadgeColors(state: AssignmentDisplayState): Triple<String, Color, Color> {
    return when (state) {
        AssignmentDisplayState.GRADED -> Triple(
            "Graded",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        AssignmentDisplayState.SUBMITTED -> Triple(
            "Submitted",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        AssignmentDisplayState.DRAFT -> Triple(
            "Draft",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AssignmentDisplayState.DUE_SOON -> Triple(
            "Due soon",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        AssignmentDisplayState.OVERDUE -> Triple(
            "Overdue",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        AssignmentDisplayState.UPCOMING -> Triple(
            "Upcoming",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AssignmentDisplayState.NO_DUE_DATE -> Triple(
            "Open",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
