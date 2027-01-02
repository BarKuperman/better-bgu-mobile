package com.betterbgu.app.feature.zoom

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.betterbgu.app.core.security.ExternalLinkOpener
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.AppErrorState
import com.betterbgu.app.ui.theme.AppRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.calendar.CalendarExportHelper
import com.betterbgu.app.core.network.MoodleZoomParsers
import com.betterbgu.app.core.network.ZoomMeetingState
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.formatLastUpdated
import com.betterbgu.app.ui.theme.rememberCourseAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseZoomContent(
    uiState: CourseZoomUiState,
    onRefresh: () -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleShowPast: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val courseAccent = rememberCourseAccent(uiState.courseAccentColorHex, uiState.courseId)

    AppRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        if (uiState.isInitialLoading) {
            Box(modifier = Modifier.fillMaxSize())
        } else {
            ReadableWidthContainer(
                maxWidth = 860.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                val hasNoContentAtAll = uiState.scheduledGroups.isEmpty() &&
                    uiState.directLinks.isEmpty() &&
                    uiState.hiddenPastCount == 0 &&
                    uiState.searchQuery.isBlank()

                if (hasNoContentAtAll && !uiState.isRefreshing) {
                    if (!uiState.errorMessage.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppErrorState(
                                message = uiState.errorMessage.orEmpty(),
                                onRetry = onRefresh,
                                secondaryActionLabel = if (uiState.hasZoomActivityModule && !uiState.primaryZoomActivityUrl.isNullOrBlank()) {
                                    "Open in Moodle"
                                } else {
                                    null
                                },
                                onSecondaryAction = if (uiState.hasZoomActivityModule && !uiState.primaryZoomActivityUrl.isNullOrBlank()) {
                                    { openMoodleCustomTab(context, uiState.primaryZoomActivityUrl) }
                                } else {
                                    null
                                },
                            )
                        }
                    } else {
                        ZoomEmptyState(
                            hasZoomActivityModule = uiState.hasZoomActivityModule,
                            primaryZoomActivityUrl = uiState.primaryZoomActivityUrl,
                            onRefresh = onRefresh,
                            onOpenInMoodle = { url -> openMoodleCustomTab(context, url) },
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!uiState.errorMessage.isNullOrBlank()) {
                            item(key = "zoom_error") {
                                AppErrorBanner(
                                    message = uiState.errorMessage.orEmpty(),
                                    onRetry = onRefresh,
                                    onDismiss = onDismissError,
                                )
                            }
                        }

                        // Metadata + optional search / past-meetings toggle
                        item(key = "zoom_controls") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (uiState.totalUnfilteredItems > 3 || uiState.searchQuery.isNotEmpty()) {
                                    OutlinedTextField(
                                        value = uiState.searchQuery,
                                        onValueChange = onSearchChange,
                                        placeholder = {
                                            Text(
                                                text = "Search topic, host, or group...",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Outlined.Search, contentDescription = null)
                                        },
                                        trailingIcon = {
                                            if (uiState.searchQuery.isNotEmpty()) {
                                                IconButton(onClick = { onSearchChange("") }) {
                                                    Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                                                }
                                            }
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }

                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    val summaryParts = buildList {
                                        if (uiState.totalActiveScheduled > 0) {
                                            add("${uiState.totalActiveScheduled} upcoming")
                                        }
                                        if (uiState.totalDirectLinks > 0) {
                                            add("${uiState.totalDirectLinks} course link${if (uiState.totalDirectLinks == 1) "" else "s"}")
                                        }
                                    }.joinToString(" · ")

                                    val metaLine = buildString {
                                        if (uiState.lastUpdatedMs > 0L) {
                                            append("Updated ${formatLastUpdated(uiState.lastUpdatedMs)}")
                                        } else {
                                            append("Pull down to refresh")
                                        }
                                        if (summaryParts.isNotBlank()) {
                                            append(" · ")
                                            append(summaryParts)
                                        }
                                    }

                                    Text(
                                        text = metaLine,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )

                                    if (uiState.hiddenPastCount > 0) {
                                        FilterChip(
                                            selected = uiState.showPastMeetings,
                                            onClick = onToggleShowPast,
                                            label = {
                                                Text(
                                                    text = if (uiState.showPastMeetings) {
                                                        "Past shown (${uiState.hiddenPastCount})"
                                                    } else {
                                                        "Show past (${uiState.hiddenPastCount})"
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Scheduled meetings from Moodle mod/zoom
                        if (uiState.scheduledGroups.isNotEmpty()) {
                            val showGroupTitles = uiState.scheduledGroups.size > 1
                            uiState.scheduledGroups.forEach { group ->
                                item(key = "zoom_group_header_${group.cmId}") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        BidiText(
                                            text = if (showGroupTitles) group.activityName else "Upcoming Meetings",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "${group.meetings.size}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }

                                items(
                                    items = group.meetings,
                                    key = { "meeting_${it.entity.id}" },
                                ) { row ->
                                    ZoomMeetingCard(
                                        row = row,
                                        accentContainer = courseAccent?.container,
                                        accentOnContainer = courseAccent?.onContainer,
                                        onJoin = {
                                            if (row.entity.joinUrl.isNotBlank()) {
                                                openZoomMeetingLink(context, row.entity.joinUrl)
                                            } else {
                                                onShowSnackbar("No join link available for this meeting")
                                            }
                                        },
                                        onCopyLink = {
                                            if (row.entity.joinUrl.isNotBlank()) {
                                                copyZoomUrlToClipboard(context, row.entity.topic, row.entity.joinUrl)
                                                onShowSnackbar("Zoom link copied")
                                            }
                                        },
                                        onAddToCalendar = {
                                            CalendarExportHelper.openInsertZoomMeetingIntent(
                                                activityContext = context,
                                                meeting = row.entity,
                                                courseName = uiState.courseName,
                                            ).onFailure { err ->
                                                onShowSnackbar(
                                                    com.betterbgu.app.core.error.AppErrorMapper.message(
                                                        throwable = err,
                                                        fallback = "Could not open calendar app.",
                                                        source = com.betterbgu.app.core.error.ErrorSource.CALENDAR,
                                                    ),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        } else if (uiState.hiddenPastCount > 0 && !uiState.showPastMeetings && uiState.searchQuery.isBlank()) {
                            item(key = "only_past_banner") {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "No upcoming scheduled meetings (${uiState.hiddenPastCount} past hidden)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = onToggleShowPast) {
                                            Text("Show")
                                        }
                                    }
                                }
                            }
                        }

                        // Direct Zoom URL modules from Course Page (clearly marked as NOT from the regular list)
                        if (uiState.directLinks.isNotEmpty()) {
                            item(key = "direct_links_header") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = if (uiState.scheduledGroups.isNotEmpty()) 8.dp else 2.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Link,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "Direct Course Page Links",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    Text(
                                        text = "Posted directly on the course page — not from the scheduled Zoom meetings list",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            items(
                                items = uiState.directLinks,
                                key = { "direct_${it.cmId}" },
                            ) { link ->
                                DirectZoomLinkCard(
                                    link = link,
                                    onOpen = {
                                        if (MoodleZoomParsers.isDirectZoomUrl(link.url)) {
                                            openZoomMeetingLink(context, link.url)
                                        } else {
                                            openMoodleCustomTab(context, link.url)
                                        }
                                    },
                                    onCopyLink = {
                                        copyZoomUrlToClipboard(context, link.title, link.url)
                                        onShowSnackbar("Link copied")
                                    },
                                )
                            }
                        }

                        if (uiState.searchQuery.isNotBlank() &&
                            uiState.scheduledGroups.isEmpty() &&
                            uiState.directLinks.isEmpty()
                        ) {
                            item(key = "zoom_search_empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 40.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Videocam,
                                            contentDescription = null,
                                            modifier = Modifier.size(40.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        )
                                        Text(
                                            text = "No Zoom links match \"${uiState.searchQuery.trim()}\"",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "zoom_bottom_spacer") {
                            Spacer(modifier = Modifier.height(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZoomMeetingCard(
    row: ZoomMeetingRowUi,
    accentContainer: Color?,
    accentOnContainer: Color?,
    onJoin: () -> Unit,
    onCopyLink: () -> Unit,
    onAddToCalendar: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isUrgent = row.state == ZoomMeetingState.LIVE || row.state == ZoomMeetingState.STARTING_SOON
    val isPast = row.state == ZoomMeetingState.PAST

    val statusLabel = when (row.state) {
        ZoomMeetingState.LIVE -> "Live now"
        ZoomMeetingState.STARTING_SOON -> "Starting soon"
        ZoomMeetingState.TODAY -> "Today"
        ZoomMeetingState.UPCOMING -> "Upcoming"
        ZoomMeetingState.PAST -> "Ended"
        ZoomMeetingState.UNSCHEDULED -> "Scheduled"
    }
    val statusContainer = when (row.state) {
        ZoomMeetingState.LIVE -> scheme.errorContainer
        ZoomMeetingState.STARTING_SOON -> scheme.tertiaryContainer
        ZoomMeetingState.TODAY -> accentContainer ?: scheme.primaryContainer
        ZoomMeetingState.UPCOMING -> scheme.secondaryContainer
        ZoomMeetingState.PAST, ZoomMeetingState.UNSCHEDULED -> scheme.surfaceContainerHighest
    }
    val statusContent = when (row.state) {
        ZoomMeetingState.LIVE -> scheme.onErrorContainer
        ZoomMeetingState.STARTING_SOON -> scheme.onTertiaryContainer
        ZoomMeetingState.TODAY -> accentOnContainer ?: scheme.onPrimaryContainer
        ZoomMeetingState.UPCOMING -> scheme.onSecondaryContainer
        ZoomMeetingState.PAST, ZoomMeetingState.UNSCHEDULED -> scheme.onSurfaceVariant
    }

    val borderStroke = when {
        row.state == ZoomMeetingState.LIVE -> BorderStroke(1.5.dp, scheme.error.copy(alpha = 0.65f))
        row.state == ZoomMeetingState.STARTING_SOON -> BorderStroke(1.2.dp, scheme.tertiary.copy(alpha = 0.55f))
        else -> BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f))
    }

    Surface(
        shape = com.betterbgu.app.ui.theme.StudyCardShape,
        color = if (isPast) scheme.surfaceContainerLow.copy(alpha = 0.65f) else scheme.surfaceContainerLow,
        border = borderStroke,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Top badges: status + mode + countdown
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = statusContainer,
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = statusContent,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }

                if (row.entity.modeText.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = scheme.surfaceContainerHigh,
                    ) {
                        BidiText(
                            text = row.entity.modeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                if (row.countdownText.isNotBlank() && row.state != ZoomMeetingState.LIVE) {
                    Text(
                        text = row.countdownText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isUrgent) FontWeight.Bold else FontWeight.Medium,
                        color = if (isUrgent) scheme.primary else scheme.onSurfaceVariant,
                    )
                }
            }

            // Topic
            BidiText(
                text = row.entity.topic,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isPast) scheme.onSurfaceVariant else scheme.onSurface,
            )

            // Metadata rows: time/duration, host, meeting ID
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (row.timeRangeText.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = scheme.onSurfaceVariant,
                        )
                        val timeLine = buildString {
                            append(row.timeRangeText)
                            if (row.durationText.isNotBlank()) {
                                append(" (${row.durationText})")
                            }
                        }
                        Text(
                            text = timeLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }

                if (row.entity.host.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Person,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = scheme.onSurfaceVariant,
                        )
                        BidiText(
                            text = row.entity.host,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }

                if (!row.meetingIdDisplay.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tag,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                        )
                        Text(
                            text = "Meeting ID: ${row.meetingIdDisplay}",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                        )
                    }
                }
            }

            // Actions row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (row.entity.joinUrl.isNotBlank()) {
                        if (isPast) {
                            OutlinedButton(
                                onClick = onJoin,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Videocam,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Join", maxLines = 1, softWrap = false)
                            }
                        } else {
                            Button(
                                onClick = onJoin,
                                colors = if (row.state == ZoomMeetingState.LIVE) {
                                    ButtonDefaults.buttonColors(
                                        containerColor = scheme.error,
                                        contentColor = scheme.onError,
                                    )
                                } else {
                                    ButtonDefaults.buttonColors()
                                },
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Videocam,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (row.state == ZoomMeetingState.LIVE) "Join Now" else "Join",
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onCopyLink,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy", maxLines = 1, softWrap = false)
                        }
                    }
                }

                if (row.entity.startTimeEpochMs > 0L) {
                    IconButton(onClick = onAddToCalendar) {
                        Icon(
                            imageVector = Icons.Outlined.CalendarToday,
                            contentDescription = "Add meeting to calendar",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectZoomLinkCard(
    link: DirectZoomLinkUi,
    onOpen: () -> Unit,
    onCopyLink: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = com.betterbgu.app.ui.theme.StudyCardShape,
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.tertiary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = scheme.tertiaryContainer,
                ) {
                    Text(
                        text = "Course page link",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onTertiaryContainer,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }

                if (link.sectionName.isNotBlank()) {
                    BidiText(
                        text = link.sectionName,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            BidiText(
                text = link.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )

            if (link.descriptionPreview.isNotBlank()) {
                BidiText(
                    text = link.descriptionPreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            if (!link.meetingIdDisplay.isNullOrBlank()) {
                Text(
                    text = "Meeting ID: ${link.meetingIdDisplay}",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                )
            }
            if (link.linkPreview.isNotBlank()) {
                Text(
                    text = link.linkPreview,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(
                    onClick = onOpen,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Link", maxLines = 1, softWrap = false)
                }

                OutlinedButton(
                    onClick = onCopyLink,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZoomEmptyState(
    hasZoomActivityModule: Boolean,
    primaryZoomActivityUrl: String?,
    onRefresh: () -> Unit,
    onOpenInMoodle: (String) -> Unit,
) {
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
                imageVector = Icons.Outlined.Videocam,
                contentDescription = null,
                modifier = Modifier.size(52.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "No Zoom links found",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (hasZoomActivityModule) {
                    "There are no upcoming meetings listed on this course's Zoom page right now."
                } else {
                    "This course doesn't have a Zoom activity or direct Zoom links posted on Moodle."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Refresh")
                }
                if (hasZoomActivityModule && !primaryZoomActivityUrl.isNullOrBlank()) {
                    OutlinedButton(onClick = { onOpenInMoodle(primaryZoomActivityUrl) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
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

/**
 * Launches a Zoom join URL via `ACTION_VIEW` first so Android App Links open the native Zoom
 * app directly when installed, falling back to a Chrome Custom Tab otherwise.
 */
internal fun openZoomMeetingLink(context: Context, url: String) {
    ExternalLinkOpener.openZoomMeetingUrl(context, url)
}

private fun openMoodleCustomTab(context: Context, url: String) {
    ExternalLinkOpener.openWebUrl(context, url)
}

private fun copyZoomUrlToClipboard(context: Context, label: String, url: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label.ifBlank { "Zoom Link" }, url))
}
