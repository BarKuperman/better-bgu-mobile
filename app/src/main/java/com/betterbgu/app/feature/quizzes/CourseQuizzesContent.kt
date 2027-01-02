package com.betterbgu.app.feature.quizzes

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
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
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
import com.betterbgu.app.core.network.QuizDisplayState
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.formatLastUpdated
import com.betterbgu.app.ui.theme.rememberCourseAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseQuizzesContent(
    viewModel: CourseQuizzesViewModel,
    onOpenQuiz: (Long) -> Unit,
    modifier: Modifier = Modifier,
    selectedQuizId: Long? = null,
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
                val totalAll = (uiState.counts[QuizFilter.ALL] ?: 0) + (uiState.counts[QuizFilter.MUTED] ?: 0)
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
                                "Pull down or tap Refresh to load quizzes"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        val total = uiState.counts[QuizFilter.ALL] ?: 0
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
                            val visibleFilters = QuizFilter.entries.filter { f ->
                                when (f) {
                                    QuizFilter.MUTED -> (uiState.counts[QuizFilter.MUTED] ?: 0) > 0 || uiState.filter == QuizFilter.MUTED
                                    QuizFilter.IN_PROGRESS -> (uiState.counts[QuizFilter.IN_PROGRESS] ?: 0) > 0 || uiState.filter == QuizFilter.IN_PROGRESS
                                    else -> true
                                }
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
                                    imageVector = Icons.Outlined.Quiz,
                                    contentDescription = null,
                                    modifier = Modifier.size(44.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = if (uiState.lastSyncedAtMs == 0L) {
                                        "Quizzes haven't been synced yet"
                                    } else if (uiState.filter != QuizFilter.ALL) {
                                        "No quizzes match \"${uiState.filter.label}\""
                                    } else {
                                        "No visible quizzes found in this course"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(onClick = viewModel::refresh) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Refresh quizzes")
                                }
                            }
                        }
                    }
                } else {
                    items(uiState.items, key = { it.entity.quizId }) { row ->
                        QuizCard(
                            row = row,
                            showCourseName = false,
                            onClick = { onOpenQuiz(row.entity.quizId) },
                            onToggleMute = { viewModel.toggleMute(row.entity) },
                            isSelected = selectedQuizId == row.entity.quizId,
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
internal fun QuizCard(
    row: QuizRowUi,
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
        quizBadgeColors(row.state)
    }
    val courseAccent = rememberCourseAccent(row.courseAccentColorHex, row.entity.courseId)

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = courseAccent?.container ?: MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        BidiText(
                            text = entity.courseName,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = courseAccent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    ) {
                        Text(
                            text = "Quiz",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BidiText(
                    text = entity.name,
                    style = MaterialTheme.typography.titleMedium,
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
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }

            // Close date & countdown row
            if (entity.timeCloseMs > 0L) {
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
                        tint = if (row.state == QuizDisplayState.DUE_SOON || row.state == QuizDisplayState.IN_PROGRESS) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    val countdownColor = when (row.state) {
                        QuizDisplayState.DUE_SOON, QuizDisplayState.IN_PROGRESS -> MaterialTheme.colorScheme.primary
                        QuizDisplayState.CLOSED -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(
                        text = buildAnnotatedString {
                            append(row.closeText)
                            append(" · ")
                            withStyle(SpanStyle(color = countdownColor, fontWeight = FontWeight.Medium)) {
                                append(row.countdownText)
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Compact meta pills row: time limit, attempts, best grade, mute
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (entity.timeLimitSec > 0) Icons.Outlined.Timer else Icons.Outlined.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = if (entity.timeLimitSec > 0) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        Text(
                            text = row.timeLimitText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Text(
                        text = row.attemptsText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (entity.bestGradeFormatted.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Grade,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                BidiText(
                                    text = entity.bestGradeFormatted,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }

                if (onToggleMute != null) {
                    Surface(
                        onClick = onToggleMute,
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Icon(
                            imageVector = if (entity.isMuted) {
                                Icons.Outlined.NotificationsActive
                            } else {
                                Icons.Outlined.NotificationsOff
                            },
                            contentDescription = if (entity.isMuted) "Unmute quiz" else "Mute quiz",
                            modifier = Modifier
                                .padding(5.dp)
                                .size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun quizBadgeColors(state: QuizDisplayState): Triple<String, Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return when (state) {
        QuizDisplayState.IN_PROGRESS -> Triple("In Progress", scheme.tertiaryContainer, scheme.onTertiaryContainer)
        QuizDisplayState.DUE_SOON -> Triple("Due Soon", scheme.errorContainer, scheme.onErrorContainer)
        QuizDisplayState.UPCOMING -> Triple("Upcoming", scheme.secondaryContainer, scheme.onSecondaryContainer)
        QuizDisplayState.OPEN -> Triple("Open", scheme.secondaryContainer, scheme.onSecondaryContainer)
        QuizDisplayState.NOT_YET_OPEN -> Triple("Not Open Yet", scheme.surfaceContainerHigh, scheme.onSurfaceVariant)
        QuizDisplayState.GRADED -> Triple("Graded", scheme.primaryContainer, scheme.onPrimaryContainer)
        QuizDisplayState.COMPLETED -> Triple("Completed", scheme.primaryContainer.copy(alpha = 0.75f), scheme.onPrimaryContainer)
        QuizDisplayState.CLOSED -> Triple("Closed", scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
    }
}
