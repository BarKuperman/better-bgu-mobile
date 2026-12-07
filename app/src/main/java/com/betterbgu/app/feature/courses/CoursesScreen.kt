package com.betterbgu.app.feature.courses

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.betterbgu.app.core.database.ContinueWatchingItem
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.rememberCourseAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoursesScreen(
    viewModel: CoursesViewModel,
    onOpenCourse: (Long) -> Unit,
    onContinueWatchingClick: (ContinueWatchingItem) -> Unit,
    onOpenWatchlist: () -> Unit,
    onOpenAcademicOverview: () -> Unit,
    onOpenAllAnnouncements: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    var accentPickerCourse by remember { mutableStateOf<CourseEntity?>(null) }
    val layoutInfo = com.betterbgu.app.ui.theme.LocalWindowLayoutInfo.current
    val courseColumns = com.betterbgu.app.ui.theme.AdaptiveLayoutRules.courseGridColumns(layoutInfo.widthDp)

    AppSnackbarEffect(uiState.snackbarMessage, viewModel::consumeSnackbar, snackbarHostState)

    androidx.compose.material3.Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Courses",
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    IconButton(onClick = onOpenWatchlist) {
                        androidx.compose.material3.BadgedBox(
                            badge = {
                                if (uiState.watchlistCount > 0) {
                                    androidx.compose.material3.Badge {
                                        Text(
                                            if (uiState.watchlistCount > 99) "99+" else uiState.watchlistCount.toString(),
                                        )
                                    }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Bookmarks,
                                contentDescription = "Video watchlist",
                            )
                        }
                    }
                    IconButton(onClick = onOpenAcademicOverview) {
                        androidx.compose.material3.BadgedBox(
                            badge = {
                                if (uiState.urgentDeadlinesCount > 0) {
                                    androidx.compose.material3.Badge {
                                        Text(
                                            if (uiState.urgentDeadlinesCount > 99) "99+" else uiState.urgentDeadlinesCount.toString(),
                                        )
                                    }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.EventNote,
                                contentDescription = "Upcoming deadlines",
                            )
                        }
                    }
                    IconButton(onClick = onOpenAllAnnouncements) {
                        androidx.compose.material3.BadgedBox(
                            badge = {
                                if (uiState.totalUnreadAnnouncements > 0) {
                                    androidx.compose.material3.Badge {
                                        Text(
                                            if (uiState.totalUnreadAnnouncements > 99) "99+" else uiState.totalUnreadAnnouncements.toString(),
                                        )
                                    }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Notifications,
                                contentDescription = "All course announcements",
                            )
                        }
                    }
                    IconButton(onClick = { viewModel.refresh(force = true) }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh courses")
                    }
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = { viewModel.refresh(force = true) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!uiState.errorMessage.isNullOrBlank()) {
                    item(key = "error_banner") {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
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
                                    Icon(
                                        Icons.Outlined.Clear,
                                        contentDescription = "Dismiss",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (uiState.continueWatching.isNotEmpty()) {
                    item(key = "continue_watching_header") {
                        Text(
                            text = "Continue Watching",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    item(key = "continue_watching_strip") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(
                                items = uiState.continueWatching,
                                key = { it.lectureId },
                            ) { item ->
                                ContinueWatchingCard(
                                    item = item,
                                    onClick = { onContinueWatchingClick(item) },
                                )
                            }
                        }
                    }
                }

                item(key = "search_and_filters") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = viewModel::onSearchQueryChange,
                            placeholder = {
                                Text(
                                    text = "Search courses...",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            trailingIcon = {
                                if (uiState.searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.onSearchQueryChange("") }) {
                                        Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = uiState.selectedFilter == CourseClassification.FAVOURITES,
                                onClick = { viewModel.selectFilter(CourseClassification.FAVOURITES) },
                                label = { Text("Starred") },
                            )
                            FilterChip(
                                selected = uiState.selectedFilter == CourseClassification.IN_PROGRESS,
                                onClick = { viewModel.selectFilter(CourseClassification.IN_PROGRESS) },
                                label = { Text("In Progress") },
                            )
                            FilterChip(
                                selected = uiState.selectedFilter == CourseClassification.ALL,
                                onClick = { viewModel.selectFilter(CourseClassification.ALL) },
                                label = { Text("All") },
                            )
                        }
                    }
                }

                if (!uiState.isInitialLoading && uiState.courses.isEmpty() && !uiState.isRefreshing) {
                    item(key = "empty_courses") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.School,
                                    contentDescription = null,
                                    modifier = Modifier.size(44.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = if (uiState.searchQuery.isNotBlank()) {
                                        "No courses match \"${uiState.searchQuery}\""
                                    } else {
                                        "No courses found in this tab"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "Pull down to refresh from BGU Moodle.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    val columns = courseColumns
                    if (columns == 1) {
                        items(
                            items = uiState.courses,
                            key = { it.id },
                        ) { course ->
                            CourseCard(
                                course = course,
                                isSyncingAll = course.id in uiState.syncingCourseIds,
                                onClick = { onOpenCourse(course.id) },
                                onLongClick = { accentPickerCourse = course },
                                onRefreshAll = { viewModel.refreshEverythingForCourse(course) },
                                onTogglePin = { viewModel.togglePin(course.id) },
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    } else {
                        val rows = uiState.courses.chunked(columns)
                        items(
                            items = rows,
                            key = { row -> "course_row_${row.first().id}" },
                        ) { rowCourses ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                rowCourses.forEach { course ->
                                    CourseCard(
                                        course = course,
                                        isSyncingAll = course.id in uiState.syncingCourseIds,
                                        onClick = { onOpenCourse(course.id) },
                                        onLongClick = { accentPickerCourse = course },
                                        onRefreshAll = { viewModel.refreshEverythingForCourse(course) },
                                        onTogglePin = { viewModel.togglePin(course.id) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(columns - rowCourses.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    accentPickerCourse?.let { target ->
        CourseAccentPickerDialog(
            courseName = target.fullname,
            initialHex = target.accentColorHex,
            onSave = { hex ->
                accentPickerCourse = null
                viewModel.setCourseAccentColor(target.id, hex)
            },
            onDismiss = { accentPickerCourse = null },
        )
    }
}

@Composable
private fun ContinueWatchingCard(
    item: ContinueWatchingItem,
    onClick: () -> Unit,
) {
    val progress = if (item.durationMs > 0L) {
        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val remainingMs = (item.durationMs - item.positionMs).coerceAtLeast(0L)

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.width(236.dp),
    ) {
        Column {
            val cwContext = androidx.compose.ui.platform.LocalContext.current
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                val cwThumbUrl = item.thumbnailUrl
                if (!cwThumbUrl.isNullOrBlank()) {
                    val thumbKey = "lecture_thumb_${item.lectureId}"
                    val request = remember(cwThumbUrl, thumbKey) {
                        coil3.request.ImageRequest.Builder(cwContext)
                            .data(cwThumbUrl)
                            .diskCacheKey(thumbKey)
                            .memoryCacheKey(thumbKey)
                            .diskCachePolicy(coil3.request.CachePolicy.ENABLED)
                            .memoryCachePolicy(coil3.request.CachePolicy.ENABLED)
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = "Resume",
                        tint = Color.White,
                    )
                }
                if (remainingMs > 0L) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = "${formatMinutesLeft(remainingMs)} left",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter),
                )
            }
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (item.courseName.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        BidiText(
                            text = item.courseName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                BidiText(
                    text = item.lectureTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CourseCard(
    course: CourseEntity,
    isSyncingAll: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRefreshAll: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val courseAccent = rememberCourseAccent(course.accentColorHex)

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (course.isPinned) {
                MaterialTheme.colorScheme.surfaceContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (courseAccent != null) {
                Box(
                    modifier = Modifier
                        .width(5.dp)
                        .height(82.dp)
                        .background(courseAccent.accent),
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val courseContext = androidx.compose.ui.platform.LocalContext.current
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(courseAccent?.container ?: MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.School,
                        contentDescription = null,
                        tint = courseAccent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    val imgUrl = course.courseImage
                    val isRasterUrl = !imgUrl.isNullOrBlank() &&
                        !imgUrl.endsWith("noimg.jpg", ignoreCase = true) &&
                        !imgUrl.startsWith("data:", ignoreCase = true)
                    if (isRasterUrl) {
                        val imgKey = "course_img_${course.id}"
                        val request = remember(imgUrl, imgKey) {
                            coil3.request.ImageRequest.Builder(courseContext)
                                .data(imgUrl)
                                .diskCacheKey(imgKey)
                                .memoryCacheKey(imgKey)
                                .diskCachePolicy(coil3.request.CachePolicy.ENABLED)
                                .memoryCachePolicy(coil3.request.CachePolicy.ENABLED)
                                .build()
                        }
                        AsyncImage(
                            model = request,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BidiText(
                    text = course.fullname,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (course.teachers.isNotBlank()) {
                    BidiText(
                        text = course.teachers,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (course.courseCategory.isNotBlank()) {
                    BidiText(
                        text = course.courseCategory,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (course.isFavourite) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = "Starred",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(
                    onClick = onRefreshAll,
                    enabled = !isSyncingAll,
                    modifier = Modifier.size(38.dp),
                ) {
                    if (isSyncingAll) {
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh everything for this course",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                IconButton(
                    onClick = onTogglePin,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = if (course.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = if (course.isPinned) "Unpin course" else "Pin course",
                        tint = if (course.isPinned) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        }
    }
}

private fun formatMinutesLeft(remainingMs: Long): String {
    val totalMinutes = ((remainingMs + 59_999L) / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60L
    val mins = totalMinutes % 60L
    return if (hours > 0L) "${hours}h ${mins}m" else "${mins}m"
}
