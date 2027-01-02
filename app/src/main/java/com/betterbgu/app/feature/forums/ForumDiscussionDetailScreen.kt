package com.betterbgu.app.feature.forums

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
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.SubdirectoryArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.network.AnnouncementAttachment
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.repository.AnnouncementDiffRules
import com.betterbgu.app.core.repository.ForumSyncRules
import com.betterbgu.app.core.repository.ThreadedForumReply
import com.betterbgu.app.feature.announcements.AttachmentCard
import com.betterbgu.app.feature.announcements.HtmlBlocksRenderer
import com.betterbgu.app.feature.announcements.PrivateReplyPill
import com.betterbgu.app.feature.announcements.openAnnouncementLink
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.feature.announcements.PostContentContainer

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ForumDiscussionDetailScreen(
    viewModel: ForumDiscussionDetailViewModel,
    showCourseJumpButton: Boolean,
    onNavigateBack: () -> Unit,
    onOpenCourse: (Long) -> Unit,
    isEmbedded: Boolean = false,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    AppSnackbarEffect(uiState.snackbarMessage, viewModel::consumeSnackbar, snackbarHostState)

    val discussion = uiState.discussion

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
                                text = discussion?.forumName?.ifBlank { "Discussion" } ?: "Discussion",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!discussion?.courseName.isNullOrBlank()) {
                                BidiText(
                                    text = discussion!!.courseName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (discussion != null) {
                            IconButton(onClick = viewModel::toggleWatchThread) {
                                Icon(
                                    imageVector = if (discussion.watchReplies) {
                                        Icons.Filled.NotificationsActive
                                    } else {
                                        Icons.Outlined.NotificationsNone
                                    },
                                    contentDescription = if (discussion.watchReplies) {
                                        "Stop watching thread"
                                    } else {
                                        "Watch thread for replies"
                                    },
                                    tint = if (discussion.watchReplies) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        if (showCourseJumpButton && discussion != null) {
                            TextButton(onClick = { onOpenCourse(discussion.courseId) }) {
                                Icon(
                                    imageVector = Icons.Outlined.School,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Course", maxLines = 1, softWrap = false)
                            }
                        }
                        val moodleUrl = discussion?.discussionUrl?.takeIf { it.isNotBlank() }
                        if (moodleUrl != null) {
                            IconButton(onClick = { openAnnouncementLink(context, moodleUrl) }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = "Open in Moodle to reply",
                                )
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
                                text = discussion?.forumName?.ifBlank { "Discussion" } ?: "Discussion",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!discussion?.courseName.isNullOrBlank()) {
                                BidiText(
                                    text = discussion!!.courseName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                        if (discussion != null) {
                            IconButton(onClick = viewModel::toggleWatchThread) {
                                Icon(
                                    imageVector = if (discussion.watchReplies) {
                                        Icons.Filled.NotificationsActive
                                    } else {
                                        Icons.Outlined.NotificationsNone
                                    },
                                    contentDescription = if (discussion.watchReplies) {
                                        "Stop watching thread"
                                    } else {
                                        "Watch thread for replies"
                                    },
                                    tint = if (discussion.watchReplies) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        if (showCourseJumpButton && discussion != null) {
                            TextButton(onClick = { onOpenCourse(discussion.courseId) }) {
                                Icon(
                                    imageVector = Icons.Outlined.School,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Course", maxLines = 1, softWrap = false)
                            }
                        }
                        val moodleUrl = discussion?.discussionUrl?.takeIf { it.isNotBlank() }
                        if (moodleUrl != null) {
                            IconButton(onClick = { openAnnouncementLink(context, moodleUrl) }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = "Open in Moodle to reply",
                                )
                            }
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        if (discussion == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                if (uiState.isLoadingDetail) {
                    CircularProgressIndicator()
                } else {
                    val err = uiState.loadError
                    if (err != null) {
                        AppErrorState(
                            error = err,
                            onRetry = { viewModel.loadDetail(forceRefresh = true) },
                        )
                    } else {
                        AppErrorState(
                            message = "This discussion isn't cached on this device yet.",
                            title = "Discussion unavailable",
                            onRetry = { viewModel.loadDetail(forceRefresh = true) },
                        )
                    }
                }
            }
            return@Scaffold
        }

        val attachments = remember(discussion.attachmentsJson) {
            AnnouncementDiffRules.parseAttachments(discussion.attachmentsJson)
        }
        val rawReplies = remember(discussion.repliesJson) {
            AnnouncementDiffRules.parseReplies(discussion.repliesJson)
        }
        val threadedReplies = remember(rawReplies, discussion.authorName) {
            ForumSyncRules.buildThreadedReplies(
                rootAuthorName = discussion.authorName,
                replies = rawReplies,
            )
        }
        val blocks = remember(discussion.bodyHtml) {
            MoodleAnnouncementParsers.parseHtmlBlocks(
                html = discussion.bodyHtml.orEmpty(),
                baseUrl = MoodleHttpClient.BASE_URL,
            )
        }

        AppRefreshBox(
            isRefreshing = uiState.isLoadingDetail,
            onRefresh = { viewModel.loadDetail(forceRefresh = true) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            PostContentContainer(discussion.courseId) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (discussion.watchReplies) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "Watching this thread for new replies",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                // Selectable title, author metadata, and rich root post body
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        BidiText(
                            text = discussion.subject,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (discussion.authorName.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Person,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    BidiText(
                                        text = discussion.authorName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                            if (discussion.createdText.isNotBlank()) {
                                Text(
                                    text = "· ${discussion.createdText}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        HorizontalDivider()

                        if (uiState.isLoadingDetail && blocks.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            }
                        } else if (blocks.isNotEmpty()) {
                            HtmlBlocksRenderer(
                                blocks = blocks,
                                onLinkClick = { url -> openAnnouncementLink(context, url) },
                            )
                        } else if (discussion.bodyPreview.isNotBlank()) {
                            BidiText(
                                text = discussion.bodyPreview,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        } else {
                            Text(
                                text = "Pull down to load post content, or open in Moodle.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (attachments.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Attachments (${attachments.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        attachments.forEach { attachment ->
                            AttachmentCard(
                                attachment = attachment,
                                isDownloading = uiState.openingAttachmentUrl == attachment.fileUrl,
                                onClick = { viewModel.openAttachment(context, attachment) },
                            )
                        }
                    }
                }

                // Threaded replies section
                Spacer(modifier = Modifier.height(4.dp))
                HorizontalDivider()

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Forum,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            val displayedReplyCount = if (discussion.repliesJson != null) {
                                threadedReplies.size
                            } else {
                                discussion.replyCount
                            }
                            Text(
                                text = "Replies ($displayedReplyCount)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (uiState.isLoadingDetail) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            }
                        }
                        if (discussion.lastSyncedAt > 0L) {
                            Text(
                                text = "Last updated: ${com.betterbgu.app.ui.theme.formatLastUpdated(discussion.lastSyncedAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    val replyUrl = discussion.discussionUrl.takeIf { it.isNotBlank() }
                    if (replyUrl != null) {
                        OutlinedButton(onClick = { openAnnouncementLink(context, replyUrl) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reply in Moodle", maxLines = 1, softWrap = false)
                        }
                    }
                }

                if (threadedReplies.isEmpty() && !uiState.isLoadingDetail) {
                    Text(
                        text = "No replies yet. Pull down to check for new replies.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            threadedReplies.forEach { item ->
                                ThreadedReplyCard(
                                    item = item,
                                    openingAttachmentUrl = uiState.openingAttachmentUrl,
                                    onLinkClick = { url -> openAnnouncementLink(context, url) },
                                    onOpenAttachment = { att -> viewModel.openAttachment(context, att) },
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThreadedReplyCard(
    item: ThreadedForumReply,
    openingAttachmentUrl: String?,
    onLinkClick: (String) -> Unit,
    onOpenAttachment: (AnnouncementAttachment) -> Unit,
) {
    val reply = item.reply
    val replyBlocks = remember(reply.bodyHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(reply.bodyHtml, MoodleHttpClient.BASE_URL)
    }
    val indentDp = (item.depth.coerceIn(0, 3) * 14).dp
    val accentColor = when (item.depth) {
        1 -> MaterialTheme.colorScheme.primary
        2 -> MaterialTheme.colorScheme.tertiary
        3 -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val barColor = accentColor.copy(alpha = 0.7f)

    // Draw the 3dp thread bar via drawBehind (avoiding IntrinsicSize.Min around HtmlTableBlock).
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indentDp)
            .then(
                if (item.depth > 0) {
                    Modifier.drawBehind {
                        val barW = 3.dp.toPx()
                        val padY = 4.dp.toPx()
                        val barH = (size.height - padY * 2f).coerceAtLeast(0f)
                        val r = 2.dp.toPx()
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(0f, padY),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(r, r),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .padding(start = if (item.depth > 0) 11.dp else 0.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (item.depth == 0) {
                MaterialTheme.colorScheme.surfaceContainerLow
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (item.depth > 0 && !item.replyingToAuthor.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SubdirectoryArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = accentColor,
                        )
                        BidiText(
                            text = "Replying to ${item.replyingToAuthor}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (reply.authorName.isNotBlank()) {
                        BidiText(
                            text = reply.authorName,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (reply.createdText.isNotBlank()) {
                        Text(
                            text = "· ${reply.createdText}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (reply.isPrivateReply) {
                    PrivateReplyPill()
                }

                if (replyBlocks.isNotEmpty()) {
                    HtmlBlocksRenderer(blocks = replyBlocks, onLinkClick = onLinkClick)
                }

                if (reply.attachments.isNotEmpty()) {
                    reply.attachments.forEach { att ->
                        AttachmentCard(
                            attachment = att,
                            isDownloading = openingAttachmentUrl == att.fileUrl,
                            onClick = { onOpenAttachment(att) },
                        )
                    }
                }
            }
        }
    }
}
