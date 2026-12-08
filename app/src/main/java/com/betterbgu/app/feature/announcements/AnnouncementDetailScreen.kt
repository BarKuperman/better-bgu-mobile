package com.betterbgu.app.feature.announcements

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.betterbgu.app.core.network.AnnouncementAttachment
import com.betterbgu.app.core.network.AnnouncementReply
import com.betterbgu.app.core.network.HtmlBlock
import com.betterbgu.app.core.network.HtmlInlineSpan
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.repository.AnnouncementDiffRules
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ReadableWidthContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnnouncementDetailScreen(
    viewModel: AnnouncementDetailViewModel,
    showCourseJumpButton: Boolean,
    onNavigateBack: () -> Unit,
    onOpenCourse: (Long) -> Unit,
    isEmbedded: Boolean = false,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    AppSnackbarEffect(uiState.snackbarMessage, viewModel::consumeSnackbar, snackbarHostState)

    val announcement = uiState.announcement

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
                        BidiText(
                            text = announcement?.courseName?.ifBlank { "Announcement" } ?: "Announcement",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (showCourseJumpButton && announcement != null) {
                            TextButton(onClick = { onOpenCourse(announcement.courseId) }) {
                                Icon(
                                    imageVector = Icons.Outlined.School,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Course")
                            }
                        }
                        val moodleUrl = announcement?.discussionUrl?.takeIf { it.isNotBlank() }
                        if (moodleUrl != null) {
                            IconButton(onClick = { openAnnouncementLink(context, moodleUrl) }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = "Open in Moodle",
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            } else {
                TopAppBar(
                    title = {
                        BidiText(
                            text = announcement?.courseName?.ifBlank { "Announcement" } ?: "Announcement",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (showCourseJumpButton && announcement != null) {
                            TextButton(onClick = { onOpenCourse(announcement.courseId) }) {
                                Icon(
                                    imageVector = Icons.Outlined.School,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Course")
                            }
                        }
                        val moodleUrl = announcement?.discussionUrl?.takeIf { it.isNotBlank() }
                        if (moodleUrl != null) {
                            IconButton(onClick = { openAnnouncementLink(context, moodleUrl) }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = "Open in Moodle",
                                )
                            }
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        if (announcement == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                if (uiState.isLoadingDetail) {
                    CircularProgressIndicator()
                } else {
                    Text(
                        text = "Announcement not found",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@Scaffold
        }

        val attachments = remember(announcement.attachmentsJson) {
            AnnouncementDiffRules.parseAttachments(announcement.attachmentsJson)
        }
        val replies = remember(announcement.repliesJson) {
            AnnouncementDiffRules.parseReplies(announcement.repliesJson)
        }
        val blocks = remember(announcement.bodyHtml) {
            MoodleAnnouncementParsers.parseHtmlBlocks(
                html = announcement.bodyHtml.orEmpty(),
                baseUrl = MoodleHttpClient.BASE_URL,
            )
        }

        PullToRefreshBox(
            isRefreshing = uiState.isLoadingDetail,
            onRefresh = viewModel::loadDetail,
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
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Selectable title, metadata, and rich formatted body with clickable links
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        BidiText(
                            text = announcement.subject,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (announcement.authorName.isNotBlank()) {
                                Icon(
                                    imageVector = Icons.Outlined.Person,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                BidiText(
                                    text = announcement.authorName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            if (announcement.createdText.isNotBlank()) {
                                Text(
                                    text = "· ${announcement.createdText}",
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
                                    .padding(vertical = 28.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            }
                        } else if (blocks.isNotEmpty()) {
                            HtmlBlocksRenderer(
                                blocks = blocks,
                                onLinkClick = { url -> openAnnouncementLink(context, url) },
                            )
                        } else if (announcement.bodyPreview.isNotBlank()) {
                            BidiText(
                                text = announcement.bodyPreview,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        } else {
                            Text(
                                text = "No message body available offline. Pull down to refresh or open in Moodle.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Attachments
                if (attachments.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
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

                // Follow-up replies (also fully selectable with clickable links)
                if (replies.isNotEmpty() || (uiState.isLoadingDetail && announcement.replyCount > 0)) {
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider()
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
                        Text(
                            text = "Replies (${replies.size.coerceAtLeast(announcement.replyCount)})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (uiState.isLoadingDetail) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        }
                    }

                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            replies.forEach { reply ->
                                ReplyCard(
                                    reply = reply,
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

@Composable
internal fun HtmlBlocksRenderer(
    blocks: List<HtmlBlock>,
    onLinkClick: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        blocks.forEach { block ->
            when (block) {
                is HtmlBlock.Heading -> {
                    val baseStyle = when (block.level) {
                        1, 2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    }.copy(fontWeight = FontWeight.Bold)
                    RichSpansText(
                        spans = block.spans,
                        style = baseStyle,
                        onLinkClick = onLinkClick,
                    )
                }

                is HtmlBlock.Paragraph -> {
                    RichSpansText(
                        spans = block.spans,
                        style = MaterialTheme.typography.bodyLarge,
                        onLinkClick = onLinkClick,
                    )
                }

                is HtmlBlock.BulletItem -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = block.prefix,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        RichSpansText(
                            spans = block.spans,
                            style = MaterialTheme.typography.bodyLarge,
                            onLinkClick = onLinkClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is HtmlBlock.Image -> {
                    AsyncImage(
                        model = block.url,
                        contentDescription = block.alt.ifBlank { null },
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    )
                }

                is HtmlBlock.Divider -> {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    )
                }

                is HtmlBlock.Table -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .width(IntrinsicSize.Max),
                        ) {
                            val colCount = block.rows.maxOfOrNull { it.size } ?: 0
                            block.rows.forEachIndexed { rowIdx, cells ->
                                val isHeader = block.hasHeaderRow && rowIdx == 0
                                if (rowIdx > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isHeader) {
                                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f)
                                            } else {
                                                androidx.compose.ui.graphics.Color.Transparent
                                            },
                                        )
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    for (c in 0 until colCount) {
                                        val cellSpans = cells.getOrNull(c).orEmpty()
                                        Box(
                                            modifier = Modifier.widthIn(min = 84.dp, max = 240.dp),
                                        ) {
                                            if (cellSpans.isNotEmpty()) {
                                                RichSpansText(
                                                    spans = cellSpans,
                                                    style = if (isHeader) {
                                                        MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                                    } else {
                                                        MaterialTheme.typography.bodyMedium
                                                    },
                                                    onLinkClick = onLinkClick,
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
        }
    }
}

@Composable
private fun RichSpansText(
    spans: List<HtmlInlineSpan>,
    style: TextStyle,
    onLinkClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val annotated = remember(spans, linkColor, codeBg) {
        buildAnnotatedString {
            for (span in spans) {
                when (span) {
                    is HtmlInlineSpan.Plain -> append(span.text)
                    is HtmlInlineSpan.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(span.text)
                    }
                    is HtmlInlineSpan.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(span.text)
                    }
                    is HtmlInlineSpan.Code -> withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBg,
                        ),
                    ) {
                        append(span.text)
                    }
                    is HtmlInlineSpan.Link -> {
                        val link = LinkAnnotation.Url(
                            url = span.url,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    textDecoration = TextDecoration.Underline,
                                    fontWeight = FontWeight.Medium,
                                ),
                            ),
                            linkInteractionListener = { onLinkClick(span.url) },
                        )
                        withLink(link) {
                            append(span.text)
                        }
                    }
                }
            }
        }
    }

    Text(
        text = annotated,
        style = style.merge(TextStyle(textDirection = TextDirection.Content)),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
internal fun AttachmentCard(
    attachment: AnnouncementAttachment,
    isDownloading: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.AttachFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                BidiText(
                    text = attachment.filename,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (attachment.fileSize > 0L) {
                    Text(
                        text = formatAttachmentSize(attachment.fileSize),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (isDownloading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
    }
}

@Composable
internal fun PrivateReplyPill() {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Text(
                text = "Private reply",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

@Composable
private fun ReplyCard(
    reply: AnnouncementReply,
    openingAttachmentUrl: String?,
    onLinkClick: (String) -> Unit,
    onOpenAttachment: (AnnouncementAttachment) -> Unit,
) {
    val replyBlocks = remember(reply.bodyHtml) {
        MoodleAnnouncementParsers.parseHtmlBlocks(reply.bodyHtml, MoodleHttpClient.BASE_URL)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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

private fun formatAttachmentSize(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format("%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

internal fun openAnnouncementLink(context: Context, url: String) {
    val uri = Uri.parse(url)
    if (url.startsWith("mailto:", ignoreCase = true) || url.startsWith("tel:", ignoreCase = true)) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        return
    }
    runCatching {
        CustomTabsIntent.Builder()
            .setShowTitle(true)
            .build()
            .launchUrl(context, uri)
    }.onFailure {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        }
    }
}
