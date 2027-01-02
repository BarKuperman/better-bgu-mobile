package com.betterbgu.app.feature.assignments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import com.betterbgu.app.ui.theme.AppErrorState
import com.betterbgu.app.ui.theme.AppRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.repository.AnnouncementDiffRules
import com.betterbgu.app.feature.announcements.AttachmentCard
import com.betterbgu.app.feature.announcements.HtmlBlocksRenderer
import com.betterbgu.app.feature.announcements.openAnnouncementLink
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.formatLastUpdated

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssignmentDetailScreen(
    viewModel: AssignmentDetailViewModel,
    showCourseJump: Boolean,
    onNavigateBack: () -> Unit,
    onOpenCourse: (Long) -> Unit,
    isEmbedded: Boolean = false,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    AppSnackbarEffect(uiState.snackbarEvent, viewModel::consumeSnackbar, snackbarHostState)

    val assignment = uiState.assignment

    Scaffold(
        contentWindowInsets = if (isEmbedded) WindowInsets(0, 0, 0, 0) else com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState, scaffoldHandlesSystemBars = !isEmbedded) },
        topBar = {
            if (isEmbedded) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BidiText(
                                text = assignment?.name ?: "Assignment",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!assignment?.courseName.isNullOrBlank()) {
                                BidiText(
                                    text = assignment!!.courseName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (assignment != null) {
                            IconButton(onClick = viewModel::toggleMute) {
                                Icon(
                                    imageVector = if (assignment.isMuted) {
                                        Icons.Outlined.NotificationsActive
                                    } else {
                                        Icons.Outlined.NotificationsOff
                                    },
                                    contentDescription = if (assignment.isMuted) "Unmute assignment" else "Mute assignment",
                                )
                            }
                        }
                        IconButton(onClick = viewModel::refresh) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh status")
                        }
                        if (!assignment?.assignUrl.isNullOrBlank()) {
                            IconButton(onClick = { openAnnouncementLink(context, assignment!!.assignUrl) }) {
                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in Moodle")
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            } else {
                TopAppBar(
                    title = {
                        Column {
                            BidiText(
                                text = assignment?.name ?: "Assignment",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!assignment?.courseName.isNullOrBlank()) {
                                BidiText(
                                    text = assignment!!.courseName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (assignment != null) {
                            IconButton(onClick = viewModel::toggleMute) {
                                Icon(
                                    imageVector = if (assignment.isMuted) {
                                        Icons.Outlined.NotificationsActive
                                    } else {
                                        Icons.Outlined.NotificationsOff
                                    },
                                    contentDescription = if (assignment.isMuted) "Unmute assignment" else "Mute assignment",
                                )
                            }
                        }
                        IconButton(onClick = viewModel::refresh) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh status")
                        }
                        if (!assignment?.assignUrl.isNullOrBlank()) {
                            IconButton(onClick = { openAnnouncementLink(context, assignment!!.assignUrl) }) {
                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in Moodle")
                            }
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        if (assignment == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                if (uiState.isRefreshing) {
                    CircularProgressIndicator()
                } else {
                    val err = uiState.loadError
                    if (err != null) {
                        AppErrorState(
                            error = err,
                            onRetry = viewModel::refresh,
                        )
                    } else {
                        AppErrorState(
                            message = "Assignment details aren't cached yet.",
                            title = "Assignment unavailable",
                            onRetry = viewModel::refresh,
                        )
                    }
                }
            }
            return@Scaffold
        }

        val nowMs = remember(assignment.lastSyncedAt, assignment.statusSyncedAt) { System.currentTimeMillis() }
        val displayState = remember(assignment, nowMs) {
            MoodleAssignmentsGradesParsers.classifyAssignmentState(
                submissionStatus = assignment.submissionStatus,
                isGraded = assignment.isGraded,
                gradeForDisplay = assignment.gradeForDisplay,
                dueDateMs = assignment.dueDateMs,
                extensionDueDateMs = assignment.extensionDueDateMs,
                nowMs = nowMs,
            )
        }
        val (statusLabel, badgeBg, badgeFg) = assignmentBadgeColors(displayState)
        val introBlocks = remember(assignment.introHtml) {
            MoodleAnnouncementParsers.parseHtmlBlocks(assignment.introHtml, MoodleHttpClient.BASE_URL)
        }
        val activityBlocks = remember(assignment.activityHtml) {
            MoodleAnnouncementParsers.parseHtmlBlocks(assignment.activityHtml, MoodleHttpClient.BASE_URL)
        }
        val submittedTextBlocks = remember(assignment.submittedTextHtml) {
            MoodleAnnouncementParsers.parseHtmlBlocks(assignment.submittedTextHtml, MoodleHttpClient.BASE_URL)
        }
        val feedbackBlocks = remember(assignment.feedbackCommentHtml) {
            MoodleAnnouncementParsers.parseHtmlBlocks(assignment.feedbackCommentHtml, MoodleHttpClient.BASE_URL)
        }
        val introAttachments = remember(assignment.introAttachmentsJson) {
            AnnouncementDiffRules.parseAttachments(assignment.introAttachmentsJson)
        }
        val submittedFiles = remember(assignment.submittedFilesJson) {
            AnnouncementDiffRules.parseAttachments(assignment.submittedFilesJson)
        }
        val feedbackFiles = remember(assignment.feedbackFilesJson) {
            AnnouncementDiffRules.parseAttachments(assignment.feedbackFilesJson)
        }

        AppRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            ReadableWidthContainer(
                modifier = Modifier.fillMaxSize(),
                maxWidth = 760.dp,
            ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (showCourseJump && assignment.courseId > 0L) {
                    TextButton(onClick = { onOpenCourse(assignment.courseId) }) {
                        Icon(Icons.Outlined.School, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open course")
                    }
                }

                // Status & Dates card
                Surface(
                    shape = com.betterbgu.app.ui.theme.StudyCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BidiText(
                            text = assignment.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Surface(shape = RoundedCornerShape(999.dp), color = badgeBg) {
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = badgeFg,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                            if (assignment.gradeForDisplay.isNotBlank() && assignment.gradeForDisplay != "-") {
                                BidiText(
                                    text = "Grade: ${assignment.gradeForDisplay}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else if (assignment.maxGrade > 0) {
                                Text(
                                    text = "Max ${assignment.maxGrade} pts",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            InfoBox(
                                label = "Due date",
                                value = MoodleAssignmentsGradesParsers.formatDueDate(assignment.effectiveDueDateMs),
                                modifier = Modifier.weight(1f),
                            )
                            InfoBox(
                                label = "Submission mode",
                                value = if (assignment.isTeamSubmission) "Group" else "Individual",
                                modifier = Modifier.weight(1f),
                            )
                        }

                        if (assignment.extensionDueDateMs > 0L) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Extension granted: ${MoodleAssignmentsGradesParsers.formatDueDate(assignment.extensionDueDateMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }

                        if (assignment.cutoffDateMs > 0L) {
                            Text(
                                text = "Cut-off date: ${MoodleAssignmentsGradesParsers.formatDueDate(assignment.cutoffDateMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (assignment.effectiveDueDateMs > 0L) {
                            androidx.compose.material3.FilledTonalButton(
                                onClick = { viewModel.addToCalendar(context) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = androidx.compose.material.icons.Icons.Outlined.Event,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Add to Calendar")
                            }
                        }

                        val updatedAt = maxOf(assignment.statusSyncedAt, assignment.lastSyncedAt)
                        if (updatedAt > 0L) {
                            Text(
                                text = "Last updated: ${formatLastUpdated(updatedAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Instructions & Starter Files
                if (introBlocks.isNotEmpty() || activityBlocks.isNotEmpty() || introAttachments.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SelectionContainer {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Instructions",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (introBlocks.isNotEmpty()) {
                                    HtmlBlocksRenderer(
                                        blocks = introBlocks,
                                        onLinkClick = { url -> openAnnouncementLink(context, url) },
                                    )
                                }
                                if (activityBlocks.isNotEmpty()) {
                                    HtmlBlocksRenderer(
                                        blocks = activityBlocks,
                                        onLinkClick = { url -> openAnnouncementLink(context, url) },
                                    )
                                }
                                if (introAttachments.isNotEmpty()) {
                                    introAttachments.forEach { att ->
                                        AttachmentCard(
                                            attachment = att,
                                            isDownloading = uiState.openingAttachmentUrl == att.fileUrl,
                                            onClick = { viewModel.openAttachment(context, att) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Your Submission
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Your Submission",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (assignment.submittedAtMs > 0L) {
                            Text(
                                text = "Last modified: ${MoodleAssignmentsGradesParsers.formatShortDateTime(assignment.submittedAtMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (submittedTextBlocks.isNotEmpty()) {
                            SelectionContainer {
                                HtmlBlocksRenderer(
                                    blocks = submittedTextBlocks,
                                    onLinkClick = { url -> openAnnouncementLink(context, url) },
                                )
                            }
                        }
                        if (submittedFiles.isNotEmpty()) {
                            submittedFiles.forEach { att ->
                                AttachmentCard(
                                    attachment = att,
                                    isDownloading = uiState.openingAttachmentUrl == att.fileUrl,
                                    onClick = { viewModel.openAttachment(context, att) },
                                )
                            }
                        } else if (submittedTextBlocks.isEmpty()) {
                            Text(
                                text = if (assignment.submissionStatus.equals("submitted", ignoreCase = true)) {
                                    "Submitted (no attached files)."
                                } else {
                                    "No submission uploaded yet."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Grader Feedback
                if (feedbackBlocks.isNotEmpty() || feedbackFiles.isNotEmpty() || assignment.gradedAtMs > 0L) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Grader Feedback",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (assignment.gradedAtMs > 0L) {
                                Text(
                                    text = "Graded: ${MoodleAssignmentsGradesParsers.formatShortDateTime(assignment.gradedAtMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (feedbackBlocks.isNotEmpty()) {
                                SelectionContainer {
                                    HtmlBlocksRenderer(
                                        blocks = feedbackBlocks,
                                        onLinkClick = { url -> openAnnouncementLink(context, url) },
                                    )
                                }
                            }
                            if (feedbackFiles.isNotEmpty()) {
                                feedbackFiles.forEach { att ->
                                    AttachmentCard(
                                        attachment = att,
                                        isDownloading = uiState.openingAttachmentUrl == att.fileUrl,
                                        onClick = { viewModel.openAttachment(context, att) },
                                    )
                                }
                            }
                        }
                    }
                }

                // Open / Submit in Moodle CTA
                if (assignment.assignUrl.isNotBlank()) {
                    Button(
                        onClick = { openAnnouncementLink(context, assignment.assignUrl) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open / Submit in Moodle")
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
            }
            }
        }
    }
}

@Composable
private fun InfoBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
