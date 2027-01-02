package com.betterbgu.app.feature.quizzes

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.network.MoodleQuizParsers
import com.betterbgu.app.core.network.QuizAttemptSummary
import com.betterbgu.app.core.repository.AnnouncementDiffRules
import com.betterbgu.app.feature.announcements.AttachmentCard
import com.betterbgu.app.feature.announcements.HtmlBlocksRenderer
import com.betterbgu.app.feature.announcements.openAnnouncementLink
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import com.betterbgu.app.ui.theme.formatLastUpdated

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuizDetailScreen(
    viewModel: QuizDetailViewModel,
    showCourseJump: Boolean,
    onNavigateBack: () -> Unit,
    onOpenCourse: (Long) -> Unit,
    onOpenAttemptQuestions: (quizId: Long, attemptId: Long, isReview: Boolean) -> Unit,
    isEmbedded: Boolean = false,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    AppSnackbarEffect(uiState.snackbarEvent, viewModel::consumeSnackbar, snackbarHostState)

    val quiz = uiState.quiz

    Scaffold(
        contentWindowInsets = if (isEmbedded) WindowInsets(0, 0, 0, 0) else appScaffoldContentWindowInsets(),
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
                                text = quiz?.name ?: "Quiz",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!quiz?.courseName.isNullOrBlank()) {
                                BidiText(
                                    text = quiz!!.courseName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (quiz != null) {
                            IconButton(onClick = viewModel::toggleMute) {
                                Icon(
                                    imageVector = if (quiz.isMuted) {
                                        Icons.Outlined.NotificationsActive
                                    } else {
                                        Icons.Outlined.NotificationsOff
                                    },
                                    contentDescription = if (quiz.isMuted) "Unmute quiz" else "Mute quiz",
                                )
                            }
                        }
                        IconButton(onClick = viewModel::refresh) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh quiz")
                        }
                        if (!quiz?.quizUrl.isNullOrBlank()) {
                            IconButton(onClick = { openAnnouncementLink(context, quiz!!.quizUrl) }) {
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
                                text = quiz?.name ?: "Quiz",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!quiz?.courseName.isNullOrBlank()) {
                                BidiText(
                                    text = quiz!!.courseName,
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
                        if (quiz != null) {
                            IconButton(onClick = viewModel::toggleMute) {
                                Icon(
                                    imageVector = if (quiz.isMuted) {
                                        Icons.Outlined.NotificationsActive
                                    } else {
                                        Icons.Outlined.NotificationsOff
                                    },
                                    contentDescription = if (quiz.isMuted) "Unmute quiz" else "Mute quiz",
                                )
                            }
                        }
                        IconButton(onClick = viewModel::refresh) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh quiz")
                        }
                        if (!quiz?.quizUrl.isNullOrBlank()) {
                            IconButton(onClick = { openAnnouncementLink(context, quiz!!.quizUrl) }) {
                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in Moodle")
                            }
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        if (quiz == null) {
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
                            message = "Quiz details aren't cached yet.",
                            title = "Quiz unavailable",
                            onRetry = viewModel::refresh,
                        )
                    }
                }
            }
            return@Scaffold
        }

        val nowMs = remember(quiz.lastSyncedAt, quiz.statusSyncedAt) { System.currentTimeMillis() }
        val displayState = remember(quiz, nowMs) {
            MoodleQuizParsers.classifyQuizState(
                hasInProgressAttempt = quiz.hasInProgressAttempt,
                attemptCount = quiz.attemptCount,
                maxAttempts = quiz.maxAttempts,
                latestAttemptState = quiz.latestAttemptState,
                bestGradeRaw = quiz.bestGradeRaw,
                bestGradeFormatted = quiz.bestGradeFormatted,
                timeOpenMs = quiz.timeOpenMs,
                timeCloseMs = quiz.timeCloseMs,
                nowMs = nowMs,
            )
        }
        val (statusLabel, badgeBg, badgeFg) = quizBadgeColors(displayState)
        val introBlocks = remember(quiz.introHtml) {
            MoodleAnnouncementParsers.parseHtmlBlocks(quiz.introHtml, MoodleHttpClient.BASE_URL)
        }
        val introAttachments = remember(quiz.introAttachmentsJson) {
            AnnouncementDiffRules.parseAttachments(quiz.introAttachmentsJson)
        }
        val attempts = remember(quiz.attemptsJson) {
            MoodleQuizParsers.decodeAttempts(quiz.attemptsJson)
        }
        val accessRules = remember(quiz.accessRulesJson) {
            MoodleQuizParsers.decodeStringList(quiz.accessRulesJson)
        }
        val preventReasons = remember(quiz.preventAccessReasonsJson) {
            MoodleQuizParsers.decodeStringList(quiz.preventAccessReasonsJson)
        }
        val inProgressAttempt = attempts.lastOrNull { it.state == "inprogress" || it.state == "overdue" }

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
                    // Header & Status Summary Card
                    Surface(
                        shape = com.betterbgu.app.ui.theme.StudyCardShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = badgeBg,
                                ) {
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
                                if (quiz.timeLimitSec > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Timer,
                                                contentDescription = null,
                                                modifier = Modifier.size(13.dp),
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                            )
                                            Text(
                                                text = MoodleQuizParsers.formatTimeLimit(quiz.timeLimitSec),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }
                                if (showCourseJump && quiz.courseId > 0L) {
                                    TextButton(onClick = { onOpenCourse(quiz.courseId) }) {
                                        Icon(Icons.Outlined.School, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Course", maxLines = 1, softWrap = false)
                                    }
                                }
                            }

                            BidiText(
                                text = quiz.name,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )

                            if (quiz.bestGradeFormatted.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Grade,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = MoodleQuizParsers.formatGradeMethod(quiz.gradeMethod),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                            )
                                            Text(
                                                text = quiz.bestGradeFormatted,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                }
                            }

                            // Primary Moodle action + Calendar button (stacked full-width so neither label truncates)
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (quiz.quizUrl.isNotBlank()) {
                                    Button(
                                        onClick = { openAnnouncementLink(context, quiz.quizUrl) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (quiz.hasInProgressAttempt) "Continue in Moodle" else "Open Quiz in Moodle",
                                        )
                                    }
                                }
                                if (quiz.timeCloseMs > 0L) {
                                    OutlinedButton(
                                        onClick = { viewModel.addToCalendar(context) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Event,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Add to Calendar")
                                    }
                                }
                            }

                            if (quiz.statusSyncedAt > 0L) {
                                Text(
                                    text = "Updated ${formatLastUpdated(quiz.statusSyncedAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // Active In-Progress Attempt Banner (strictly read-only viewer — never starts or submits)
                    if (inProgressAttempt != null) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Visibility,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                    Text(
                                        text = "Attempt #${inProgressAttempt.attemptNumber} is in progress",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                }
                                val startedNote = if (inProgressAttempt.timeStartMs > 0L) {
                                    "Started ${MoodleAssignmentsGradesParsers.formatDueDate(inProgressAttempt.timeStartMs)}. "
                                } else {
                                    ""
                                }
                                Text(
                                    text = "${startedNote}You can read the questions here without modifying or submitting anything. Use Moodle to enter answers and submit.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                                FilledTonalButton(
                                    onClick = {
                                        onOpenAttemptQuestions(quiz.quizId, inProgressAttempt.attemptId, false)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("View Questions (Read-Only)")
                                }
                            }
                        }
                    }

                    // Prevent-access notices (if Moodle reported any restrictions)
                    if (preventReasons.isNotEmpty() || quiz.hasPassword) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Lock,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                    Text(
                                        text = "Access Restrictions",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                                if (quiz.hasPassword) {
                                    Text(
                                        text = "• Password required in Moodle",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                                preventReasons.forEach { reason ->
                                    BidiText(
                                        text = "• $reason",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                            }
                        }
                    }

                    // Schedule & Rules Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Schedule & Rules",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            if (quiz.timeOpenMs > 0L) {
                                QuizMetaRow(
                                    label = "Opens",
                                    value = MoodleAssignmentsGradesParsers.formatDueDate(quiz.timeOpenMs),
                                )
                            }
                            if (quiz.timeCloseMs > 0L) {
                                QuizMetaRow(
                                    label = "Closes",
                                    value = "${MoodleAssignmentsGradesParsers.formatDueDate(quiz.timeCloseMs)} (${MoodleQuizParsers.formatCloseCountdown(quiz.timeCloseMs, nowMs)})",
                                )
                            } else {
                                QuizMetaRow(label = "Closes", value = "No close date")
                            }
                            QuizMetaRow(
                                label = "Time limit",
                                value = MoodleQuizParsers.formatTimeLimit(quiz.timeLimitSec),
                            )
                            QuizMetaRow(
                                label = "Attempts",
                                value = MoodleQuizParsers.formatAttemptsSummary(quiz.attemptCount, quiz.maxAttempts),
                            )
                            QuizMetaRow(
                                label = "Grading",
                                value = if (quiz.maxGrade > 0.0) {
                                    "${MoodleQuizParsers.formatGradeMethod(quiz.gradeMethod)} (max ${if (quiz.maxGrade == quiz.maxGrade.toLong().toDouble()) quiz.maxGrade.toLong() else quiz.maxGrade})"
                                } else {
                                    MoodleQuizParsers.formatGradeMethod(quiz.gradeMethod)
                                },
                            )
                            if (accessRules.isNotEmpty()) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                )
                                accessRules.forEach { rule ->
                                    BidiText(
                                        text = "• $rule",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    // Instructions / Intro Card
                    if (introBlocks.isNotEmpty() || introAttachments.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Instructions",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                if (introBlocks.isNotEmpty()) {
                                    SelectionContainer {
                                        HtmlBlocksRenderer(
                                            blocks = introBlocks,
                                            onLinkClick = { url -> openAnnouncementLink(context, url) },
                                        )
                                    }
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

                    // Attempts & Read-Only Question Review Section
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Attempts & Questions",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )

                            if (attempts.isEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Info,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = "No attempts yet. Moodle only exposes quiz questions once an attempt is started or finished. Better BGU never starts quizzes or timers for you — open the quiz in Moodle when you're ready.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            } else {
                                attempts.forEach { attempt ->
                                    QuizAttemptRowCard(
                                        attempt = attempt,
                                        isCachedOffline = attempt.attemptId in uiState.cachedAttemptIds,
                                        canReview = quiz.canReviewMyAttempts,
                                        onViewQuestions = { isReview ->
                                            onOpenAttemptQuestions(quiz.quizId, attempt.attemptId, isReview)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }
}

@Composable
private fun QuizMetaRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 84.dp, max = 120.dp),
        )
        BidiText(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuizAttemptRowCard(
    attempt: QuizAttemptSummary,
    isCachedOffline: Boolean,
    canReview: Boolean,
    onViewQuestions: (isReview: Boolean) -> Unit,
) {
    val isInProgress = attempt.state == "inprogress" || attempt.state == "overdue"
    val isFinished = attempt.state == "finished"
    val stateLabel = when (attempt.state) {
        "inprogress" -> "In progress"
        "overdue" -> "Overdue"
        "finished" -> "Finished"
        "abandoned" -> "Never submitted"
        else -> attempt.state.replaceFirstChar { it.uppercaseChar() }
    }
    val dateLine = when {
        attempt.timeFinishMs > 0L -> "Finished ${MoodleAssignmentsGradesParsers.formatDueDate(attempt.timeFinishMs)}"
        attempt.timeStartMs > 0L -> "Started ${MoodleAssignmentsGradesParsers.formatDueDate(attempt.timeStartMs)}"
        else -> ""
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Attempt #${attempt.attemptNumber}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (isCachedOffline) {
                        Icon(
                            imageVector = Icons.Outlined.DownloadDone,
                            contentDescription = "Cached offline",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (attempt.scaledGradeFormatted.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        BidiText(
                            text = attempt.scaledGradeFormatted,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isInProgress) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ) {
                    Text(
                        text = stateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isInProgress) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }

            if (dateLine.isNotBlank()) {
                Text(
                    text = dateLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (isInProgress) {
                OutlinedButton(
                    onClick = { onViewQuestions(false) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("View Questions (Read-Only)")
                }
            } else if (isFinished && canReview) {
                OutlinedButton(
                    onClick = { onViewQuestions(true) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isCachedOffline) "Review Questions (Offline Ready)" else "Review Questions")
                }
            } else if (isFinished) {
                Text(
                    text = "Review is currently restricted by instructor settings.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
