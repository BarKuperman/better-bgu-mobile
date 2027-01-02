package com.betterbgu.app.feature.announcements

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.AppRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.feature.forums.ForumDiscussionCard
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import com.betterbgu.app.ui.theme.AnimatedDetailPane
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.DetailEmptyPlaceholder
import com.betterbgu.app.ui.theme.ListDetailPane
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.ReadableWidthContainer

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AllAnnouncementsScreen(
    viewModel: AllAnnouncementsViewModel,
    onNavigateBack: () -> Unit,
    onOpenAnnouncement: (Long) -> Unit,
    onOpenForumDiscussion: (Long) -> Unit,
    onOpenBguInboxMessage: (String) -> Unit,
    announcementDetailPane: (@Composable (Long) -> Unit)? = null,
    forumDiscussionDetailPane: (@Composable (Long) -> Unit)? = null,
    bguInboxDetailPane: (@Composable (String) -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val layoutInfo = LocalWindowLayoutInfo.current
    val snackbarHostState = remember { SnackbarHostState() }
    val useTwoPane = layoutInfo.useTwoPane &&
        AdaptiveLayoutRules.canFitTwoPanes(layoutInfo.widthDp) &&
        (announcementDetailPane != null || forumDiscussionDetailPane != null || bguInboxDetailPane != null)
    var selectedAnnouncementId by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedForumDiscussionId by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedBguMessageId by rememberSaveable { mutableStateOf<String?>(null) }

    AppSnackbarEffect(uiState.snackbarMessage, viewModel::consumeSnackbar, snackbarHostState)

    val activeTabUnread = when (uiState.selectedTab) {
        NotificationsHubTab.ANNOUNCEMENTS -> uiState.totalUnreadCount
        NotificationsHubTab.WATCHED_FORUMS -> uiState.unreadWatchedForumsCount
        NotificationsHubTab.BGU_INBOX -> uiState.unreadBguInboxCount
    }

    Scaffold(
        contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "Notifications",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (uiState.combinedUnreadCount > 0) {
                                Text(
                                    text = "${uiState.combinedUnreadCount} unread",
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
                        if (activeTabUnread > 0) {
                            IconButton(onClick = viewModel::markAllRead) {
                                Icon(Icons.Outlined.DoneAll, contentDescription = "Mark all read")
                            }
                        }
                        IconButton(onClick = { viewModel.refresh(forceAll = true) }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh notifications")
                        }
                    },
                )

                NotificationsHubTabRow(
                    selectedTab = uiState.selectedTab,
                    announcementsUnread = uiState.totalUnreadCount,
                    forumsUnread = uiState.unreadWatchedForumsCount,
                    bguInboxUnread = uiState.unreadBguInboxCount,
                    onSelectTab = viewModel::selectTab,
                )
            }
        },
    ) { innerPadding ->
        val listContent: @Composable () -> Unit = {
            AppRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = { viewModel.refresh(forceAll = true) },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 10.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!uiState.errorMessage.isNullOrBlank()) {
                        item(key = "all_ann_error") {
                            AppErrorBanner(
                                message = uiState.errorMessage.orEmpty(),
                                tone = if (
                                    uiState.announcements.isNotEmpty() ||
                                    uiState.watchedForumItems.isNotEmpty() ||
                                    uiState.bguInboxMessages.isNotEmpty()
                                ) {
                                    com.betterbgu.app.core.error.AppErrorTone.WARNING
                                } else {
                                    com.betterbgu.app.core.error.AppErrorTone.ERROR
                                },
                                onRetry = { viewModel.refresh(forceAll = true) },
                                onDismiss = viewModel::dismissError,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }

                    item(key = "all_ann_filters") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = uiState.searchQuery,
                                onValueChange = viewModel::onSearchQueryChange,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                                placeholder = {
                                    Text(
                                        text = when (uiState.selectedTab) {
                                            NotificationsHubTab.ANNOUNCEMENTS -> "Search announcements..."
                                            NotificationsHubTab.WATCHED_FORUMS -> "Search watched forums..."
                                            NotificationsHubTab.BGU_INBOX -> "Search BGU Inbox..."
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (uiState.searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.onSearchQueryChange("") }) {
                                            Icon(Icons.Outlined.Clear, contentDescription = "Clear")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            if (uiState.selectedTab == NotificationsHubTab.ANNOUNCEMENTS) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    FilterChip(
                                        selected = uiState.selectedFilter == AllAnnouncementsFilter.ALL,
                                        onClick = { viewModel.selectFilter(AllAnnouncementsFilter.ALL) },
                                        label = { Text("All courses", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    )
                                    FilterChip(
                                        selected = uiState.selectedFilter == AllAnnouncementsFilter.STARRED,
                                        onClick = { viewModel.selectFilter(AllAnnouncementsFilter.STARRED) },
                                        label = { Text("Starred", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    )
                                    FilterChip(
                                        selected = uiState.selectedFilter == AllAnnouncementsFilter.UNREAD,
                                        onClick = { viewModel.selectFilter(AllAnnouncementsFilter.UNREAD) },
                                        label = {
                                            Text(
                                                if (uiState.totalUnreadCount > 0) "Unread (${uiState.totalUnreadCount})" else "Unread",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                    )
                                }
                            } else if (uiState.selectedTab == NotificationsHubTab.BGU_INBOX) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    FilterChip(
                                        selected = !uiState.bguInboxUnreadOnly,
                                        onClick = { viewModel.setBguInboxUnreadOnly(false) },
                                        label = { Text("All messages", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    )
                                    FilterChip(
                                        selected = uiState.bguInboxUnreadOnly,
                                        onClick = { viewModel.setBguInboxUnreadOnly(true) },
                                        label = {
                                            Text(
                                                if (uiState.unreadBguInboxCount > 0) "Unread (${uiState.unreadBguInboxCount})" else "Unread",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }

                    when (uiState.selectedTab) {
                        NotificationsHubTab.ANNOUNCEMENTS -> {
                            if (!uiState.isInitialLoading && uiState.announcements.isEmpty() && !uiState.isRefreshing) {
                                item(key = "all_ann_empty") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 32.dp, vertical = 56.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.NotificationsNone,
                                                contentDescription = null,
                                                modifier = Modifier.size(48.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = when (uiState.selectedFilter) {
                                                    AllAnnouncementsFilter.UNREAD -> "You're all caught up!"
                                                    AllAnnouncementsFilter.STARRED -> "No announcements in starred courses"
                                                    AllAnnouncementsFilter.ALL -> "No course announcements yet"
                                                },
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = "Pull down to check all courses on BGU Moodle.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            } else {
                                items(
                                    items = uiState.announcements,
                                    key = { "ann_${it.discussionId}" },
                                ) { item ->
                                    AnnouncementCard(
                                        announcement = item,
                                        showCourseBadge = true,
                                        onClick = {
                                            if (useTwoPane && announcementDetailPane != null) {
                                                selectedAnnouncementId = item.discussionId
                                            } else {
                                                onOpenAnnouncement(item.discussionId)
                                            }
                                        },
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        isSelected = useTwoPane && selectedAnnouncementId == item.discussionId,
                                    )
                                }
                            }
                        }

                        NotificationsHubTab.WATCHED_FORUMS -> {
                            if (!uiState.isInitialLoading && uiState.watchedForumItems.isEmpty() && !uiState.isRefreshing) {
                                item(key = "watched_forums_empty") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 32.dp, vertical = 56.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Forum,
                                                contentDescription = null,
                                                modifier = Modifier.size(48.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = "No watched forums or threads yet",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center,
                                            )
                                            Text(
                                                text = "Tap the bell icon on any course forum or discussion thread to track new topics and replies here.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                            } else {
                                items(
                                    items = uiState.watchedForumItems,
                                    key = { "watched_disc_${it.discussionId}" },
                                ) { item ->
                                    ForumDiscussionCard(
                                        discussion = item,
                                        showCourseAndForumBadges = true,
                                        onClick = {
                                            if (useTwoPane && forumDiscussionDetailPane != null) {
                                                selectedForumDiscussionId = item.discussionId
                                            } else {
                                                onOpenForumDiscussion(item.discussionId)
                                            }
                                        },
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        isSelected = useTwoPane && selectedForumDiscussionId == item.discussionId,
                                    )
                                }
                            }
                        }

                        NotificationsHubTab.BGU_INBOX -> {
                            if (!uiState.isInitialLoading && uiState.bguInboxMessages.isEmpty() && !uiState.isRefreshing) {
                                item(key = "bgu_inbox_empty") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 32.dp, vertical = 56.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.MailOutline,
                                                contentDescription = null,
                                                modifier = Modifier.size(48.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = if (uiState.bguInboxUnreadOnly) {
                                                    "You're all caught up!"
                                                } else {
                                                    "No private BGU messages yet"
                                                },
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center,
                                            )
                                            Text(
                                                text = "Pull down to check your personal inbox on MyBGU.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                            } else {
                                items(
                                    items = uiState.bguInboxMessages,
                                    key = { "bgu_msg_${it.messageId}" },
                                ) { item ->
                                    BguInboxMessageCard(
                                        message = item,
                                        onClick = {
                                            if (useTwoPane && bguInboxDetailPane != null) {
                                                selectedBguMessageId = item.messageId
                                            } else {
                                                onOpenBguInboxMessage(item.messageId)
                                            }
                                        },
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        isSelected = useTwoPane && selectedBguMessageId == item.messageId,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (useTwoPane) {
            ListDetailPane(
                listWidth = AdaptiveLayoutRules.listPaneWidthDp(layoutInfo.widthDp).dp,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
                listPane = listContent,
                detailPane = {
                    val detailKey: Pair<NotificationsHubTab, Any?> = when (uiState.selectedTab) {
                        NotificationsHubTab.ANNOUNCEMENTS -> NotificationsHubTab.ANNOUNCEMENTS to selectedAnnouncementId
                        NotificationsHubTab.WATCHED_FORUMS -> NotificationsHubTab.WATCHED_FORUMS to selectedForumDiscussionId
                        NotificationsHubTab.BGU_INBOX -> NotificationsHubTab.BGU_INBOX to selectedBguMessageId
                    }
                    AnimatedDetailPane(targetKey = detailKey) { (tab, activeId) ->
                        when (tab) {
                            NotificationsHubTab.ANNOUNCEMENTS -> {
                                val annId = activeId as? Long
                                if (annId != null && announcementDetailPane != null) {
                                    announcementDetailPane(annId)
                                } else {
                                    DetailEmptyPlaceholder(
                                        icon = Icons.Outlined.NotificationsNone,
                                        title = "Select an announcement",
                                        subtitle = "Choose an announcement from the list to read its full message and attachments.",
                                    )
                                }
                            }
                            NotificationsHubTab.WATCHED_FORUMS -> {
                                val forumId = activeId as? Long
                                if (forumId != null && forumDiscussionDetailPane != null) {
                                    forumDiscussionDetailPane(forumId)
                                } else {
                                    DetailEmptyPlaceholder(
                                        icon = Icons.Outlined.Forum,
                                        title = "Select a discussion",
                                        subtitle = "Choose a watched forum thread from the list to read posts and replies.",
                                    )
                                }
                            }
                            NotificationsHubTab.BGU_INBOX -> {
                                val msgId = activeId as? String
                                if (msgId != null && bguInboxDetailPane != null) {
                                    bguInboxDetailPane(msgId)
                                } else {
                                    DetailEmptyPlaceholder(
                                        icon = Icons.Outlined.MailOutline,
                                        title = "Select a message",
                                        subtitle = "Choose a personal message from BGU Inbox to read its full content.",
                                    )
                                }
                            }
                        }
                    }
                },
            )
        } else {
            ReadableWidthContainer(
                maxWidth = 760.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                listContent()
            }
        }
    }
}

@Composable
private fun NotificationsHubTabRow(
    selectedTab: NotificationsHubTab,
    announcementsUnread: Int,
    forumsUnread: Int,
    bguInboxUnread: Int,
    onSelectTab: (NotificationsHubTab) -> Unit,
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(modifier = Modifier.align(Alignment.BottomCenter))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .selectableGroup()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NotificationsHubTabItem(
                label = "Announcements",
                unreadCount = announcementsUnread,
                selected = selectedTab == NotificationsHubTab.ANNOUNCEMENTS,
                onClick = { onSelectTab(NotificationsHubTab.ANNOUNCEMENTS) },
            )
            NotificationsHubTabItem(
                label = "Forums",
                unreadCount = forumsUnread,
                selected = selectedTab == NotificationsHubTab.WATCHED_FORUMS,
                onClick = { onSelectTab(NotificationsHubTab.WATCHED_FORUMS) },
            )
            NotificationsHubTabItem(
                label = "BGU Inbox",
                unreadCount = bguInboxUnread,
                selected = selectedTab == NotificationsHubTab.BGU_INBOX,
                onClick = { onSelectTab(NotificationsHubTab.BGU_INBOX) },
            )
        }
    }
}

@Composable
private fun NotificationsHubTabItem(
    label: String,
    unreadCount: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = label,
                color = contentColor,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
            if (unreadCount > 0) {
                val badgeText = if (unreadCount > 99) "99+" else unreadCount.toString()
                Surface(
                    shape = CircleShape,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }
        if (selected) {
            Box(modifier = Modifier.matchParentSize()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(contentColor, RoundedCornerShape(3.dp)),
                )
            }
        }
    }
}
