package com.betterbgu.app.feature.announcements

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.feature.forums.ForumDiscussionCard
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import com.betterbgu.app.ui.theme.AnimatedDetailPane
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.DetailEmptyPlaceholder
import com.betterbgu.app.ui.theme.ListDetailPane
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.ReadableWidthContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllAnnouncementsScreen(
    viewModel: AllAnnouncementsViewModel,
    onNavigateBack: () -> Unit,
    onOpenAnnouncement: (Long) -> Unit,
    onOpenForumDiscussion: (Long) -> Unit,
    announcementDetailPane: (@Composable (Long) -> Unit)? = null,
    forumDiscussionDetailPane: (@Composable (Long) -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val layoutInfo = LocalWindowLayoutInfo.current
    val snackbarHostState = remember { SnackbarHostState() }
    val useTwoPane = layoutInfo.useTwoPane &&
        (announcementDetailPane != null || forumDiscussionDetailPane != null)
    var selectedAnnouncementId by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedForumDiscussionId by rememberSaveable { mutableStateOf<Long?>(null) }

    AppSnackbarEffect(uiState.snackbarMessage, viewModel::consumeSnackbar, snackbarHostState)

    val activeTabUnread = if (uiState.selectedTab == NotificationsHubTab.ANNOUNCEMENTS) {
        uiState.totalUnreadCount
    } else {
        uiState.unreadWatchedForumsCount
    }

    Scaffold(
        contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text("Notifications", fontWeight = FontWeight.Bold)
                            if (uiState.combinedUnreadCount > 0) {
                                Text(
                                    text = "${uiState.combinedUnreadCount} unread across courses",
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

                PrimaryTabRow(
                    selectedTabIndex = if (uiState.selectedTab == NotificationsHubTab.ANNOUNCEMENTS) 0 else 1,
                ) {
                    Tab(
                        selected = uiState.selectedTab == NotificationsHubTab.ANNOUNCEMENTS,
                        onClick = { viewModel.selectTab(NotificationsHubTab.ANNOUNCEMENTS) },
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text("Announcements", maxLines = 1, softWrap = false)
                                if (uiState.totalUnreadCount > 0) {
                                    Badge {
                                        Text(
                                            if (uiState.totalUnreadCount > 99) "99+" else uiState.totalUnreadCount.toString(),
                                        )
                                    }
                                }
                            }
                        },
                    )
                    Tab(
                        selected = uiState.selectedTab == NotificationsHubTab.WATCHED_FORUMS,
                        onClick = { viewModel.selectTab(NotificationsHubTab.WATCHED_FORUMS) },
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text("Watched Forums", maxLines = 1, softWrap = false)
                                if (uiState.unreadWatchedForumsCount > 0) {
                                    Badge {
                                        Text(
                                            if (uiState.unreadWatchedForumsCount > 99) {
                                                "99+"
                                            } else {
                                                uiState.unreadWatchedForumsCount.toString()
                                            },
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        val listContent: @Composable () -> Unit = {
            PullToRefreshBox(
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
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = uiState.errorMessage.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = viewModel::dismissError,
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(Icons.Outlined.Clear, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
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
                                placeholder = {
                                    Text(
                                        text = if (uiState.selectedTab == NotificationsHubTab.ANNOUNCEMENTS) {
                                            "Search announcements..."
                                        } else {
                                            "Search watched forums..."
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FilterChip(
                                        selected = uiState.selectedFilter == AllAnnouncementsFilter.ALL,
                                        onClick = { viewModel.selectFilter(AllAnnouncementsFilter.ALL) },
                                        label = { Text("All courses") },
                                    )
                                    FilterChip(
                                        selected = uiState.selectedFilter == AllAnnouncementsFilter.STARRED,
                                        onClick = { viewModel.selectFilter(AllAnnouncementsFilter.STARRED) },
                                        label = { Text("Starred") },
                                    )
                                    FilterChip(
                                        selected = uiState.selectedFilter == AllAnnouncementsFilter.UNREAD,
                                        onClick = { viewModel.selectFilter(AllAnnouncementsFilter.UNREAD) },
                                        label = {
                                            Text(
                                                if (uiState.totalUnreadCount > 0) "Unread (${uiState.totalUnreadCount})" else "Unread",
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (uiState.selectedTab == NotificationsHubTab.ANNOUNCEMENTS) {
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
                    } else {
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
                    val detailKey = uiState.selectedTab to if (uiState.selectedTab == NotificationsHubTab.ANNOUNCEMENTS) {
                        selectedAnnouncementId
                    } else {
                        selectedForumDiscussionId
                    }
                    AnimatedDetailPane(targetKey = detailKey) { (tab, activeId) ->
                        if (tab == NotificationsHubTab.ANNOUNCEMENTS) {
                            if (activeId != null && announcementDetailPane != null) {
                                announcementDetailPane(activeId)
                            } else {
                                DetailEmptyPlaceholder(
                                    icon = Icons.Outlined.NotificationsNone,
                                    title = "Select an announcement",
                                    subtitle = "Choose an announcement from the list to read its full message and attachments.",
                                )
                            }
                        } else {
                            if (activeId != null && forumDiscussionDetailPane != null) {
                                forumDiscussionDetailPane(activeId)
                            } else {
                                DetailEmptyPlaceholder(
                                    icon = Icons.Outlined.Forum,
                                    title = "Select a discussion",
                                    subtitle = "Choose a watched forum thread from the list to read posts and replies.",
                                )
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
