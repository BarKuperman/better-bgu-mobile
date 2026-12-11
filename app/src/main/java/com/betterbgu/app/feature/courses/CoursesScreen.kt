package com.betterbgu.app.feature.courses

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Functions
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.database.ContinueWatchingItem
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.CountAction
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.StudyIcon
import com.betterbgu.app.ui.theme.StudyRow
import com.betterbgu.app.ui.theme.StudyTab
import com.betterbgu.app.ui.theme.StudyTabs
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import com.betterbgu.app.ui.theme.rememberCourseAccent

@Composable
fun CoursesScreen(
    viewModel: CoursesViewModel,
    onOpenCourse: (Long) -> Unit,
    onContinueWatchingClick: (ContinueWatchingItem) -> Unit,
    onOpenWatchlist: () -> Unit,
    onOpenAcademicOverview: () -> Unit,
    onOpenAllAnnouncements: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    AppSnackbarEffect(state.snackbarMessage, viewModel::consumeSnackbar, snackbar)
    CoursesContent(
        state = state,
        snackbar = snackbar,
        onOpenCourse = onOpenCourse,
        onPlay = onContinueWatchingClick,
        onWatchlist = onOpenWatchlist,
        onDeadlines = onOpenAcademicOverview,
        onUpdates = onOpenAllAnnouncements,
        onSearch = viewModel::onSearchQueryChange,
        onSelect = viewModel::selectFilter,
        onRefresh = { viewModel.refresh() },
        onDismissError = viewModel::dismissError,
        onTogglePin = viewModel::togglePin,
        onAccent = viewModel::setCourseAccentColor,
        onSync = viewModel::refreshEverythingForCourse,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CoursesContent(
    state: CoursesUiState,
    snackbar: SnackbarHostState,
    onOpenCourse: (Long) -> Unit,
    onPlay: (ContinueWatchingItem) -> Unit,
    onWatchlist: () -> Unit,
    onDeadlines: () -> Unit,
    onUpdates: () -> Unit,
    onSearch: (String) -> Unit,
    onSelect: (CourseClassification) -> Unit,
    onRefresh: () -> Unit,
    onDismissError: () -> Unit,
    onTogglePin: (Long) -> Unit,
    onAccent: (Long, String?) -> Unit,
    onSync: (CourseEntity) -> Unit,
) {
    var editing by remember { mutableStateOf<CourseEntity?>(null) }
    var searching by rememberSaveable { mutableStateOf(state.searchQuery.isNotEmpty()) }
    val columns = AdaptiveLayoutRules.courseGridColumns(LocalWindowLayoutInfo.current.widthDp)
    val grid = rememberLazyGridState()
    val refresh = { if (!state.isRefreshing) onRefresh() }
    val closeSearch = {
        searching = false
        onSearch("")
    }
    BackHandler(enabled = searching, onBack = closeSearch)

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbar) },
        topBar = {
            Column(Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets)) {
                if (searching) {
                    CourseSearch(
                        query = state.searchQuery,
                        onChange = { query ->
                            grid.requestScrollToItem(0)
                            onSearch(query)
                        },
                        onClose = closeSearch,
                    )
                } else {
                    CoursesHeader(
                        state = state,
                        onSearch = {
                            grid.requestScrollToItem(0)
                            searching = true
                        },
                        onWatchlist = onWatchlist,
                        onDeadlines = onDeadlines,
                        onUpdates = onUpdates,
                        onRefresh = refresh,
                    )
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = refresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                state.errorMessage?.let { message ->
                    item("error", span = { GridItemSpan(maxLineSpan) }) {
                        Surface(
                            shape = StudyCardShape,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.padding(bottom = 12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BidiText(
                                    text = message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f).padding(14.dp),
                                )
                                IconButton(onClick = onDismissError) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "Dismiss error")
                                }
                            }
                        }
                    }
                }
                if (!searching && state.continueWatching.isNotEmpty()) {
                    item("resume", span = { GridItemSpan(maxLineSpan) }) {
                        ContinueWatching(state.continueWatching, onPlay, Modifier.padding(bottom = 12.dp))
                    }
                }
                item("filters", span = { GridItemSpan(maxLineSpan) }) {
                    StudyTabs {
                        for ((filter, title) in courseFilters) {
                            StudyTab(title, state.selectedFilter == filter) { onSelect(filter) }
                        }
                    }
                }
                if (!state.isInitialLoading && !state.isRefreshing && state.courses.isEmpty()) {
                    item("empty", span = { GridItemSpan(maxLineSpan) }) {
                        val noMatch = state.searchQuery.isNotBlank()
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                if (noMatch) "No matches in this tab" else "No courses in this tab",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            TextButton(onClick = { if (noMatch) onSearch("") else refresh() }) {
                                Text(if (noMatch) "Clear search" else "Refresh courses")
                            }
                        }
                    }
                }
                items(state.courses, key = { it.id }) { course ->
                    CourseRow(
                        course = course,
                        syncing = course.id in state.syncingCourseIds,
                        showStar = course.isFavourite && state.selectedFilter != CourseClassification.FAVOURITES,
                        onClick = { onOpenCourse(course.id) },
                        onEdit = { editing = course },
                        onSync = { onSync(course) },
                        onPin = { onTogglePin(course.id) },
                    )
                }
            }
        }
    }

    editing?.let { course ->
        CourseAccentPickerDialog(
            courseName = course.fullname,
            initialHex = course.accentColorHex,
            courseId = course.id,
            onSave = { hex ->
                editing = null
                onAccent(course.id, hex)
            },
            onDismiss = { editing = null },
        )
    }
}

private val courseFilters = listOf(
    CourseClassification.FAVOURITES to "Starred",
    CourseClassification.IN_PROGRESS to "In progress",
    CourseClassification.ALL to "All",
)

@Composable
private fun CourseSearch(query: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
        placeholder = { Text("Search courses") },
        leadingIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close search")
            }
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
    )
    LaunchedEffect(focus) { focus.requestFocus() }
}

@Composable
private fun CoursesHeader(
    state: CoursesUiState,
    onSearch: () -> Unit,
    onWatchlist: () -> Unit,
    onDeadlines: () -> Unit,
    onUpdates: () -> Unit,
    onRefresh: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp)) {
        val spaceForTitle = 132.dp * LocalDensity.current.fontScale
        val inlineDeadlines = maxWidth >= spaceForTitle + 192.dp
        val separateTitle = maxWidth < spaceForTitle + 144.dp
        val title = @Composable { Text("Courses", style = MaterialTheme.typography.headlineLarge) }
        Column {
            if (separateTitle) title()
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (separateTitle) 48.dp else 76.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) { if (!separateTitle) title() }
                IconButton(onClick = onSearch) { Icon(Icons.Outlined.Search, contentDescription = "Search courses") }
                if (inlineDeadlines) {
                    CountAction(Icons.AutoMirrored.Outlined.EventNote, "Deadlines", state.urgentDeadlinesCount, onDeadlines)
                }
                CountAction(Icons.Outlined.Notifications, "Announcements and forums", state.totalUnreadAnnouncements, onUpdates)
                Box {
                    IconButton(onClick = { expanded = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "More actions")
                    }
                    DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                        if (!inlineDeadlines) {
                            DropdownMenuItem(
                                text = { Text("Deadlines (${state.urgentDeadlinesCount} urgent)") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.EventNote, contentDescription = null) },
                                onClick = { expanded = false; onDeadlines() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Watchlist (${state.watchlistCount})") },
                            leadingIcon = { Icon(Icons.Outlined.Bookmarks, contentDescription = null) },
                            onClick = { expanded = false; onWatchlist() },
                        )
                        DropdownMenuItem(
                            text = { Text("Refresh courses") },
                            leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                            enabled = !state.isRefreshing,
                            onClick = { expanded = false; onRefresh() },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CourseRow(
    course: CourseEntity,
    syncing: Boolean,
    showStar: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onSync: () -> Unit,
    onPin: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val accent = requireNotNull(rememberCourseAccent(course.accentColorHex, course.id))
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StudyRow(
                title = course.fullname,
                subtitle = course.teachers.ifBlank { course.courseCategory },
                modifier = Modifier.weight(1f).combinedClickable(
                    onClick = onClick,
                    onLongClickLabel = "Change course color",
                    onLongClick = onEdit,
                ),
                leading = {
                    StudyIcon(accent) {
                        val subject = remember(course.fullname) { CourseSubject.fromTitle(course.fullname) }
                        val symbol = when (subject) {
                            CourseSubject.STRUCTURES -> Icons.Outlined.Hub
                            CourseSubject.DATABASES -> Icons.Outlined.Storage
                            CourseSubject.PROGRAMMING -> Icons.Outlined.Code
                            CourseSubject.MATH -> Icons.Outlined.Functions
                            CourseSubject.SCIENCE -> Icons.Outlined.Science
                            CourseSubject.GENERAL -> Icons.Outlined.Layers
                        }
                        Icon(symbol, contentDescription = null)
                    }
                },
                trailing = {
                    if (course.isPinned) {
                        Icon(Icons.Filled.PushPin, "Pinned", Modifier.size(16.dp), tint = accent.accent)
                    }
                    if (showStar) {
                        Icon(Icons.Filled.Star, "Starred", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                    }
                },
            )
            Box {
                IconButton(onClick = { expanded = true }) {
                    if (syncing) {
                        CircularProgressIndicator(
                            Modifier.size(20.dp).semantics { contentDescription = "Syncing course, more options" },
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(Icons.Outlined.MoreVert, "Course options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(
                        text = { Text(if (course.isPinned) "Unpin course" else "Pin course") },
                        leadingIcon = { Icon(Icons.Outlined.PushPin, contentDescription = null) },
                        onClick = { expanded = false; onPin() },
                    )
                    DropdownMenuItem(
                        text = { Text("Course color") },
                        leadingIcon = { Icon(Icons.Outlined.Palette, contentDescription = null) },
                        onClick = { expanded = false; onEdit() },
                    )
                    DropdownMenuItem(
                        text = { Text(if (syncing) "Syncing course…" else "Refresh entire course") },
                        leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                        enabled = !syncing,
                        onClick = { expanded = false; onSync() },
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
