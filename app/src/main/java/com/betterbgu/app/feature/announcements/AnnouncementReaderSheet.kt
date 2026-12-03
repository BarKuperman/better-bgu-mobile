package com.betterbgu.app.feature.announcements

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import coil3.compose.AsyncImage
import com.betterbgu.app.core.database.AnnouncementEntity
import com.betterbgu.app.core.network.AnnouncementAttachment
import com.betterbgu.app.core.network.AnnouncementReply
import com.betterbgu.app.core.network.HtmlBlock
import com.betterbgu.app.core.network.HtmlInlineSpan
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.repository.AnnouncementDiffRules
import com.betterbgu.app.ui.theme.BidiText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnnouncementReaderSheet(
    announcement: AnnouncementEntity,
    isLoadingDetail: Boolean,
    openingAttachmentUrl: String?,
    showCourseJumpButton: Boolean = false,
    onOpenCourse: ((Long) -> Unit)? = null,
    onOpenAttachment: (AnnouncementAttachment) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Top bar: course badge + Open in Moodle + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (announcement.courseName.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        BidiText(
                            text = announcement.courseName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showCourseJumpButton && onOpenCourse != null) {
                        TextButton(onClick = {
                            onDismiss()
                            onOpenCourse(announcement.courseId)
                        }) {
                            Icon(
                                imageVector = Icons.Outlined.School,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Course")
                        }
                    }
                    if (announcement.discussionUrl.isNotBlank()) {
                        IconButton(onClick = { openUrlInCustomTab(context, announcement.discussionUrl) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = "Open in Moodle",
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close")
                    }
                }
            }

            // Title & metadata
            BidiText(
                text = announcement.subject,
                style = MaterialTheme.typography.titleLarge,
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

            // Main message body
            if (isLoadingDetail && blocks.isEmpty()) {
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
                    onLinkClick = { url -> openUrlInCustomTab(context, url) },
                )
            } else if (announcement.bodyPreview.isNotBlank()) {
                BidiText(
                    text = announcement.bodyPreview,
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                Text(
                    text = "No message body available offline. Pull to refresh or open in Moodle.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                            isDownloading = openingAttachmentUrl == attachment.fileUrl,
                            onClick = { onOpenAttachment(attachment) },
                        )
                    }
                }
            }

            // Follow-up replies
            if (replies.isNotEmpty() || (isLoadingDetail && announcement.replyCount > 0)) {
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
                    if (isLoadingDetail) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    replies.forEach { reply ->
                        ReplyCard(
                            reply = reply,
                            openingAttachmentUrl = openingAttachmentUrl,
                            onLinkClick = { url -> openUrlInCustomTab(context, url) },
                            onOpenAttachment = onOpenAttachment,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HtmlBlocksRenderer(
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
                        style = MaterialTheme.typography.bodyMedium,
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
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        RichSpansText(
                            spans = block.spans,
                            style = MaterialTheme.typography.bodyMedium,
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
private fun AttachmentCard(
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

internal fun openUrlInCustomTab(context: Context, url: String) {
    val uri = Uri.parse(url)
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
