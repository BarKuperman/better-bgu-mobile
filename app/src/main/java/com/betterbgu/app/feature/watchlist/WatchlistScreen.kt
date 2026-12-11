package com.betterbgu.app.feature.watchlist

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.betterbgu.app.core.database.WatchlistVideoItem
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.rememberCourseAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistScreen(
    viewModel: WatchlistViewModel,
    onNavigateBack: () -> Unit,
    onPlayVideo: (WatchlistVideoItem) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val layoutInfo = com.betterbgu.app.ui.theme.LocalWindowLayoutInfo.current
    val videoColumns = com.betterbgu.app.ui.theme.AdaptiveLayoutRules.videoGridColumns(layoutInfo.widthDp)

    AppSnackbarEffect(uiState.snackbarEvent, viewModel::consumeSnackbar, snackbarHostState)

    Scaffold(
        contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Watchlist", fontWeight = FontWeight.Bold)
                        if (uiState.totalCount > 0) {
                            Text(
                                text = "${uiState.totalCount} lecture(s) queued",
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
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (uiState.courseFilters.size > 1) {
                item(key = "course_filters") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "all_courses") {
                            FilterChip(
                                selected = uiState.selectedCourseId == null,
                                onClick = { viewModel.selectCourse(null) },
                                label = { Text("All (${uiState.totalCount})") },
                            )
                        }
                        items(uiState.courseFilters, key = { it.courseId }) { filter ->
                            FilterChip(
                                selected = uiState.selectedCourseId == filter.courseId,
                                onClick = { viewModel.selectCourse(filter.courseId) },
                                label = {
                                    Text(
                                        text = "${filter.courseName.take(24)} (${filter.count})",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            if (!uiState.isInitialLoading && uiState.items.isEmpty()) {
                item(key = "empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 64.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Bookmarks,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Your watchlist is empty",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Bookmark lectures from any course's Videos section to queue them here. Videos are automatically removed once watched.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                val columns = videoColumns
                if (columns == 1) {
                    items(uiState.items, key = { it.lectureId }) { item ->
                        WatchlistLectureCard(
                            item = item,
                            onPlay = { onPlayVideo(item) },
                            onMarkWatched = { viewModel.markWatched(item) },
                            onRemove = { viewModel.removeFromWatchlist(item) },
                        )
                    }
                } else {
                    val rows = uiState.items.chunked(columns)
                    items(rows, key = { row -> "wl_row_${row.first().lectureId}" }) { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            rowItems.forEach { item ->
                                Box(modifier = Modifier.weight(1f)) {
                                    WatchlistLectureCard(
                                        item = item,
                                        onPlay = { onPlayVideo(item) },
                                        onMarkWatched = { viewModel.markWatched(item) },
                                        onRemove = { viewModel.removeFromWatchlist(item) },
                                    )
                                }
                            }
                            repeat(columns - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun WatchlistLectureCard(
    item: WatchlistVideoItem,
    onPlay: () -> Unit,
    onMarkWatched: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val courseAccent = rememberCourseAccent(item.courseAccentColorHex, item.courseId)
    val watchFraction = if (item.durationMs > 0L) {
        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Card(
        onClick = onPlay,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (item.courseName.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = courseAccent?.container ?: MaterialTheme.colorScheme.primaryContainer,
                ) {
                    BidiText(
                        text = item.courseName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = courseAccent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(120.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.align(Alignment.Center),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!item.thumbnailUrl.isNullOrBlank()) {
                        val thumbKey = "lecture_thumb_${item.lectureId}"
                        val req = remember(item.thumbnailUrl, thumbKey) {
                            coil3.request.ImageRequest.Builder(context)
                                .data(item.thumbnailUrl)
                                .diskCacheKey(thumbKey)
                                .memoryCacheKey(thumbKey)
                                .diskCachePolicy(coil3.request.CachePolicy.ENABLED)
                                .memoryCachePolicy(coil3.request.CachePolicy.ENABLED)
                                .build()
                        }
                        AsyncImage(
                            model = req,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (item.isDualStream) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Cameraswitch,
                                    contentDescription = "Dual camera",
                                    tint = Color.White,
                                    modifier = Modifier.size(10.dp),
                                )
                                Text("DUAL", color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    if (item.durationText.isNotBlank()) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp),
                        ) {
                            Text(
                                text = item.durationText,
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    if (watchFraction > 0f) {
                        LinearProgressIndicator(
                            progress = { watchFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .align(Alignment.BottomCenter),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BidiText(
                        text = item.lectureTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = listOf(item.lecturer, item.groupName).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        BidiText(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(onClick = onMarkWatched, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = "Mark watched",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.BookmarkRemove,
                            contentDescription = "Remove from watchlist",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}
