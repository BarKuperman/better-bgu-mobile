package com.betterbgu.app.feature.quizzes

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import com.betterbgu.app.ui.theme.AppRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.network.MoodleQuizParsers
import com.betterbgu.app.core.network.ParsedQuizChoice
import com.betterbgu.app.core.network.ParsedQuizMatchPair
import com.betterbgu.app.core.network.ParsedQuizQuestion
import com.betterbgu.app.feature.announcements.HtmlBlocksRenderer
import com.betterbgu.app.feature.announcements.openAnnouncementLink
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuizAttemptQuestionsScreen(
    viewModel: QuizAttemptQuestionsViewModel,
    onNavigateBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val openExternal: (String) -> Unit = { url -> openAnnouncementLink(context, url) }

    val moodleTargetUrl = remember(uiState.quiz, uiState.detail, uiState.isReview) {
        val base = MoodleHttpClient.BASE_URL.trimEnd('/')
        val attemptId = uiState.detail?.attemptId
        when {
            attemptId != null && attemptId > 0L && uiState.isReview -> "$base/mod/quiz/review.php?attempt=$attemptId"
            attemptId != null && attemptId > 0L -> "$base/mod/quiz/attempt.php?attempt=$attemptId"
            !uiState.quiz?.quizUrl.isNullOrBlank() -> uiState.quiz!!.quizUrl
            else -> ""
        }
    }

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        BidiText(
                            text = uiState.quiz?.name ?: "Quiz Questions",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val subtitle = buildString {
                            append(if (uiState.isReview) "Attempt Review" else "Read-Only Preview")
                            val num = uiState.detail?.attemptNumber
                            if (num != null && num > 0) append(" · #$num")
                            val grade = uiState.detail?.gradeFormatted.orEmpty()
                            if (grade.isNotBlank()) append(" · $grade")
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::refresh) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh questions")
                    }
                    if (moodleTargetUrl.isNotBlank()) {
                        IconButton(onClick = { openExternal(moodleTargetUrl) }) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in Moodle")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        AppRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            ReadableWidthContainer(
                maxWidth = 760.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    uiState.isLoading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    uiState.allQuestions.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (uiState.reviewRestricted) Icons.Outlined.Lock else Icons.Outlined.Info,
                                    contentDescription = null,
                                    modifier = Modifier.size(44.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = uiState.errorMessage ?: "No questions available to display.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!uiState.reviewRestricted) {
                                        OutlinedButton(onClick = viewModel::refresh) {
                                            Text("Retry")
                                        }
                                    }
                                    if (moodleTargetUrl.isNotBlank()) {
                                        Button(onClick = { openExternal(moodleTargetUrl) }) {
                                            Icon(
                                                Icons.AutoMirrored.Outlined.OpenInNew,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Open in Moodle")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        val overallFeedbackBlocks = remember(uiState.detail?.overallFeedbackHtml) {
                            MoodleAnnouncementParsers.parseHtmlBlocks(
                                html = uiState.detail?.overallFeedbackHtml.orEmpty(),
                                baseUrl = MoodleHttpClient.BASE_URL,
                            )
                        }
                        val hasIncorrect = remember(uiState.allQuestions) {
                            uiState.allQuestions.any { q ->
                                val s = q.stateClass.lowercase()
                                s.contains("incorrect") || s.contains("wrong") || s.contains("partial") || s.contains("notanswered")
                            }
                        }
                        // Index offset for question jump strip
                        val questionStartIndex = 2 + (if (overallFeedbackBlocks.isNotEmpty()) 1 else 0) + (if (uiState.errorMessage != null) 1 else 0)

                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (!uiState.errorMessage.isNullOrBlank()) {
                                item(key = "error_banner") {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = uiState.errorMessage.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        )
                                    }
                                }
                            }

                            // Read-Only Banner
                            item(key = "readonly_banner") {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (uiState.isReview) {
                                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                                    } else {
                                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                                    },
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
                                            imageVector = Icons.Outlined.Visibility,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = if (uiState.isReview) {
                                                MaterialTheme.colorScheme.onSecondaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onTertiaryContainer
                                            },
                                        )
                                        Text(
                                            text = if (uiState.isReview) {
                                                "Read-only attempt review (${uiState.allQuestions.size} questions · saved offline)."
                                            } else {
                                                "Read-only view · Answers cannot be edited or submitted here. Open in Moodle to submit."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (uiState.isReview) {
                                                MaterialTheme.colorScheme.onSecondaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onTertiaryContainer
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }

                            // Filter chips + Quick Question Jump Strip
                            item(key = "nav_strip") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (uiState.isReview && hasIncorrect) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            QuizQuestionFilter.entries.forEach { mode ->
                                                FilterChip(
                                                    selected = uiState.filter == mode,
                                                    onClick = { viewModel.setFilter(mode) },
                                                    label = { Text(mode.label) },
                                                )
                                            }
                                        }
                                    }
                                    if (uiState.visibleQuestions.size > 1) {
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            itemsIndexed(
                                                items = uiState.visibleQuestions,
                                                key = { _, q -> "jump_${q.slot}" },
                                            ) { idx, q ->
                                                val (bg, fg) = questionStatePillColors(q.stateClass)
                                                Surface(
                                                    onClick = {
                                                        scope.launch {
                                                            listState.animateScrollToItem(questionStartIndex + idx)
                                                        }
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = bg,
                                                ) {
                                                    Text(
                                                        text = q.number.ifBlank { "${idx + 1}" },
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = fg,
                                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (overallFeedbackBlocks.isNotEmpty()) {
                                item(key = "overall_feedback") {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = "Overall Feedback",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                            SelectionContainer {
                                                HtmlBlocksRenderer(
                                                    blocks = overallFeedbackBlocks,
                                                    onLinkClick = openExternal,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            items(
                                items = uiState.visibleQuestions,
                                key = { "q_${it.slot}" },
                            ) { question ->
                                QuizQuestionCard(
                                    question = question,
                                    onLinkClick = openExternal,
                                )
                            }

                            item(key = "bottom_spacer") {
                                Spacer(modifier = Modifier.height(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuizQuestionCard(
    question: ParsedQuizQuestion,
    onLinkClick: (String) -> Unit,
) {
    val promptBlocks = remember(question.promptHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(question.promptHtml, MoodleHttpClient.BASE_URL)
    }
    val essayBlocks = remember(question.essayResponseHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(question.essayResponseHtml, MoodleHttpClient.BASE_URL)
    }
    val specificFeedbackBlocks = remember(question.specificFeedbackHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(question.specificFeedbackHtml, MoodleHttpClient.BASE_URL)
    }
    val generalFeedbackBlocks = remember(question.generalFeedbackHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(question.generalFeedbackHtml, MoodleHttpClient.BASE_URL)
    }
    val rightAnswerBlocks = remember(question.rightAnswerHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(question.rightAnswerHtml, MoodleHttpClient.BASE_URL)
    }
    val graderCommentBlocks = remember(question.graderCommentHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(question.graderCommentHtml, MoodleHttpClient.BASE_URL)
    }
    val fallbackBlocks = remember(question.rawFallbackHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(question.rawFallbackHtml, MoodleHttpClient.BASE_URL)
    }

    val (stateBg, stateFg) = questionStatePillColors(question.stateClass)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Question Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = if (question.type == "description") "Info" else "Q${question.number.ifBlank { question.slot.toString() }}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Text(
                    text = MoodleQuizParsers.formatQuestionTypeLabel(question.type),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (question.markText.isNotBlank()) {
                    Text(
                        text = question.markText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (question.status.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = stateBg,
                    ) {
                        Text(
                            text = question.status,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = stateFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            // Question Prompt
            if (promptBlocks.isNotEmpty()) {
                SelectionContainer {
                    HtmlBlocksRenderer(
                        blocks = promptBlocks,
                        onLinkClick = onLinkClick,
                    )
                }
            }

            // Multiple-Choice / True-False Options (Read-Only)
            if (question.choices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    question.choices.forEach { choice ->
                        QuizChoiceReadOnlyRow(
                            choice = choice,
                            onLinkClick = onLinkClick,
                        )
                    }
                }
            }

            // Matching Table Rows (Read-Only)
            if (question.matchPairs.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    question.matchPairs.forEach { pair ->
                        QuizMatchPairRow(pair = pair, onLinkClick = onLinkClick)
                    }
                }
            }

            // Short Answer / Numerical Response (Read-Only)
            if (!question.textResponse.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Your answer",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SelectionContainer {
                            BidiText(
                                text = question.textResponse,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            // Essay Response (Read-Only)
            if (essayBlocks.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Your response",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SelectionContainer {
                            HtmlBlocksRenderer(blocks = essayBlocks, onLinkClick = onLinkClick)
                        }
                    }
                }
            }

            // Fallback content for custom question types
            if (fallbackBlocks.isNotEmpty()) {
                SelectionContainer {
                    HtmlBlocksRenderer(blocks = fallbackBlocks, onLinkClick = onLinkClick)
                }
            }

            // Feedback & Right Answer Blocks (Review)
            if (specificFeedbackBlocks.isNotEmpty() || rightAnswerBlocks.isNotEmpty() ||
                generalFeedbackBlocks.isNotEmpty() || graderCommentBlocks.isNotEmpty()
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                if (specificFeedbackBlocks.isNotEmpty()) {
                    FeedbackCallout(
                        title = "Feedback",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        blocks = specificFeedbackBlocks,
                        onLinkClick = onLinkClick,
                    )
                }
                if (rightAnswerBlocks.isNotEmpty()) {
                    FeedbackCallout(
                        title = "Correct Answer",
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        blocks = rightAnswerBlocks,
                        onLinkClick = onLinkClick,
                    )
                }
                if (generalFeedbackBlocks.isNotEmpty()) {
                    FeedbackCallout(
                        title = "Explanation",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        blocks = generalFeedbackBlocks,
                        onLinkClick = onLinkClick,
                    )
                }
                if (graderCommentBlocks.isNotEmpty()) {
                    FeedbackCallout(
                        title = "Grader Comment",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        blocks = graderCommentBlocks,
                        onLinkClick = onLinkClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuizChoiceReadOnlyRow(
    choice: ParsedQuizChoice,
    onLinkClick: (String) -> Unit,
) {
    val labelBlocks = remember(choice.labelHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(choice.labelHtml, MoodleHttpClient.BASE_URL)
    }
    val feedbackBlocks = remember(choice.feedbackHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(choice.feedbackHtml, MoodleHttpClient.BASE_URL)
    }

    val containerColor = when {
        choice.isCorrect == true -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        choice.isCorrect == false -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        choice.isSelected -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = when {
        choice.isCorrect == true -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        choice.isCorrect == false -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
        choice.isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = when {
                        choice.isCorrect == true -> Icons.Outlined.CheckCircle
                        choice.isCorrect == false -> Icons.Outlined.Cancel
                        choice.isSelected -> Icons.Outlined.RadioButtonChecked
                        else -> Icons.Outlined.RadioButtonUnchecked
                    },
                    contentDescription = null,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp),
                    tint = when {
                        choice.isCorrect == true -> MaterialTheme.colorScheme.primary
                        choice.isCorrect == false -> MaterialTheme.colorScheme.error
                        choice.isSelected -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Box(modifier = Modifier.weight(1f)) {
                    SelectionContainer {
                        HtmlBlocksRenderer(blocks = labelBlocks, onLinkClick = onLinkClick)
                    }
                }
            }
            if (feedbackBlocks.isNotEmpty()) {
                Box(modifier = Modifier.padding(start = 26.dp)) {
                    SelectionContainer {
                        HtmlBlocksRenderer(blocks = feedbackBlocks, onLinkClick = onLinkClick)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuizMatchPairRow(
    pair: ParsedQuizMatchPair,
    onLinkClick: (String) -> Unit,
) {
    val promptBlocks = remember(pair.promptHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(pair.promptHtml, MoodleHttpClient.BASE_URL)
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SelectionContainer {
                HtmlBlocksRenderer(blocks = promptBlocks, onLinkClick = onLinkClick)
            }
            if (pair.selectedAnswer.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "→",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    BidiText(
                        text = pair.selectedAnswer,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when (pair.isCorrect) {
                            true -> MaterialTheme.colorScheme.primary
                            false -> MaterialTheme.colorScheme.error
                            null -> MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedbackCallout(
    title: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    blocks: List<com.betterbgu.app.core.network.HtmlBlock>,
    onLinkClick: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = contentColor,
            )
            SelectionContainer {
                HtmlBlocksRenderer(blocks = blocks, onLinkClick = onLinkClick)
            }
        }
    }
}

@Composable
private fun questionStatePillColors(stateClass: String): Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> {
    val scheme = MaterialTheme.colorScheme
    val s = stateClass.lowercase()
    return when {
        s.contains("right") || s == "correct" -> scheme.primaryContainer to scheme.onPrimaryContainer
        s.contains("wrong") || s == "incorrect" -> scheme.errorContainer to scheme.onErrorContainer
        s.contains("partial") -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        s.contains("saved") || s == "complete" -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.surfaceContainerHigh to scheme.onSurfaceVariant
    }
}
