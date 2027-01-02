package com.betterbgu.app.feature.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.storage.CourseStorageUsage
import com.betterbgu.app.core.storage.StorageOverview
import com.betterbgu.app.core.storage.formatStorageBytes
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.rememberCourseAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageManagerScreen(
    viewModel: StorageManagerViewModel,
    onNavigateBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val overview = uiState.overview
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingCourseDelete by remember { mutableStateOf<CourseStorageUsage?>(null) }
    var showDeleteWatchedDialog by remember { mutableStateOf(false) }
    var showDeleteAllDialog by remember { mutableStateOf(false) }

    AppSnackbarEffect(uiState.snackbarEvent, viewModel::consumeSnackbar, snackbarHostState)

    Scaffold(
        contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Storage & Offline Data",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        if (uiState.isInitialLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
            return@Scaffold
        }

        com.betterbgu.app.ui.theme.ReadableWidthContainer(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
            item(key = "summary_hero") {
                StorageSummaryHeroCard(
                    overview = overview,
                    isCleaning = uiState.isCleaning,
                    onDeleteAllClick = { showDeleteAllDialog = true },
                )
            }

            if (overview.watchedVideoCount > 0) {
                item(key = "watched_cleanup") {
                    WatchedVideosCleanupCard(
                        count = overview.watchedVideoCount,
                        bytes = overview.watchedVideoBytes,
                        enabled = !uiState.isCleaning,
                        onClick = { showDeleteWatchedDialog = true },
                    )
                }
            }

            item(key = "courses_header") {
                Text(
                    text = if (overview.courses.isEmpty()) {
                        "Per-Course Offline Storage"
                    } else {
                        "Per-Course Offline Storage (${overview.courses.size})"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            if (overview.courses.isEmpty()) {
                item(key = "courses_empty") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = com.betterbgu.app.ui.theme.StudyCardShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Storage,
                                contentDescription = null,
                                modifier = Modifier.size(36.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "No offline course downloads",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Downloaded lecture videos and offline PDFs/slides will appear here grouped by course.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(overview.courses, key = { "course_storage_${it.courseId}" }) { course ->
                    CourseStorageRowCard(
                        course = course,
                        enabled = !uiState.isCleaning,
                        onDeleteClick = { pendingCourseDelete = course },
                    )
                }
            }

            item(key = "temp_cache") {
                TemporaryCacheCard(
                    overview = overview,
                    enabled = !uiState.isCleaning && overview.totalCacheBytes > 0L,
                    onClearCache = viewModel::clearTemporaryCache,
                )
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
        }
    }

    pendingCourseDelete?.let { target ->
        CourseDeleteDialog(
            course = target,
            onDismiss = { pendingCourseDelete = null },
            onDelete = { scope ->
                pendingCourseDelete = null
                viewModel.deleteCourseStorage(target, scope)
            },
        )
    }

    if (showDeleteWatchedDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteWatchedDialog = false },
            title = { Text("Delete watched offline videos?") },
            text = {
                Text(
                    "Remove ${overview.watchedVideoCount} completed lecture download(s) that you've already marked as watched? " +
                        "This will free ${formatStorageBytes(overview.watchedVideoBytes)}. Your watch history stays intact.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteWatchedDialog = false
                        viewModel.deleteWatchedVideos()
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteWatchedDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            title = { Text("Delete all offline downloads?") },
            text = {
                Text(
                    "Remove all downloaded lecture videos (${formatStorageBytes(overview.totalVideoBytes)}) and " +
                        "offline course files (${formatStorageBytes(overview.totalFileBytes)}) across all courses? " +
                        "This will free ${formatStorageBytes(overview.totalOfflineBytes)}. You can re-download anytime from Moodle.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteAllDialog = false
                        viewModel.deleteAllDownloads()
                    },
                ) {
                    Text("Delete All", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun StorageSummaryHeroCard(
    overview: StorageOverview,
    isCleaning: Boolean,
    onDeleteAllClick: () -> Unit,
) {
    val videoColor = MaterialTheme.colorScheme.primary
    val filesColor = MaterialTheme.colorScheme.tertiary
    val cacheColor = MaterialTheme.colorScheme.secondary

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Total Offline & Cache",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = formatStorageBytes(overview.grandTotalBytes),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (overview.totalOfflineBytes > 0L) {
                    Text(
                        text = "${overview.totalVideoCount} video(s) · ${overview.totalFileCount} file(s)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Segmented proportion bar
            val total = overview.grandTotalBytes.coerceAtLeast(1L).toFloat()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                if (overview.grandTotalBytes > 0L) {
                    val vWeight = (overview.totalVideoBytes / total).coerceAtLeast(0f)
                    val fWeight = (overview.totalFileBytes / total).coerceAtLeast(0f)
                    val cWeight = (overview.totalCacheBytes / total).coerceAtLeast(0f)
                    if (vWeight > 0f) {
                        Box(
                            modifier = Modifier
                                .weight(vWeight)
                                .height(10.dp)
                                .background(videoColor),
                        )
                    }
                    if (fWeight > 0f) {
                        Box(
                            modifier = Modifier
                                .weight(fWeight)
                                .height(10.dp)
                                .background(filesColor),
                        )
                    }
                    if (cWeight > 0f) {
                        Box(
                            modifier = Modifier
                                .weight(cWeight)
                                .height(10.dp)
                                .background(cacheColor),
                        )
                    }
                }
            }

            // Legend row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                StorageLegendDot(
                    color = videoColor,
                    label = "Videos",
                    value = formatStorageBytes(overview.totalVideoBytes),
                    modifier = Modifier.weight(1f),
                )
                StorageLegendDot(
                    color = filesColor,
                    label = "Files",
                    value = formatStorageBytes(overview.totalFileBytes),
                    modifier = Modifier.weight(1f),
                )
                StorageLegendDot(
                    color = cacheColor,
                    label = "Cache",
                    value = formatStorageBytes(overview.totalCacheBytes),
                    modifier = Modifier.weight(1f),
                )
            }

            if (overview.totalOfflineBytes > 0L) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                OutlinedButton(
                    onClick = onDeleteAllClick,
                    enabled = !isCleaning,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Delete All Offline Downloads (${formatStorageBytes(overview.totalOfflineBytes)})")
                }
            }
        }
    }
}

@Composable
private fun StorageLegendDot(
    color: Color,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WatchedVideosCleanupCard(
    count: Int,
    bytes: Long,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = com.betterbgu.app.ui.theme.StudyCardShape,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.CleaningServices,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Watched offline videos",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = "$count watched video(s) · Free ${formatStorageBytes(bytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                )
            }
            FilledTonalButton(
                onClick = onClick,
                enabled = enabled,
            ) {
                Text("Clean up")
            }
        }
    }
}

@Composable
private fun CourseStorageRowCard(
    course: CourseStorageUsage,
    enabled: Boolean,
    onDeleteClick: () -> Unit,
) {
    val accent = rememberCourseAccent(course.accentColorHex, course.courseId)

    Card(
        shape = com.betterbgu.app.ui.theme.StudyCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(42.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(accent?.accent ?: MaterialTheme.colorScheme.primary),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BidiText(
                    text = course.courseName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )

                val details = buildList {
                    if (course.hasVideos) {
                        val vLabel = if (course.videoCount == 1) "1 video" else "${course.videoCount} videos"
                        add("$vLabel (${formatStorageBytes(course.videoBytes)})")
                    }
                    if (course.hasFiles) {
                        val fLabel = if (course.fileCount == 1) "1 file" else "${course.fileCount} files"
                        add("$fLabel (${formatStorageBytes(course.fileBytes)})")
                    }
                }.joinToString(" · ")

                if (details.isNotBlank()) {
                    Text(
                        text = details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = formatStorageBytes(course.totalBytes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                IconButton(
                    onClick = onDeleteClick,
                    enabled = enabled,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete offline data for ${course.courseName}",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TemporaryCacheCard(
    overview: StorageOverview,
    enabled: Boolean,
    onClearCache: () -> Unit,
) {
    Card(
        shape = com.betterbgu.app.ui.theme.StudyCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Temporary Cache",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Thumbnails (${formatStorageBytes(overview.imageCacheBytes)}) · " +
                            "Attachments (${formatStorageBytes(overview.attachmentsCacheBytes)})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = onClearCache,
                    enabled = enabled,
                ) {
                    Text("Clear (${formatStorageBytes(overview.totalCacheBytes)})")
                }
            }
        }
    }
}

@Composable
private fun CourseDeleteDialog(
    course: CourseStorageUsage,
    onDismiss: () -> Unit,
    onDelete: (CourseDeleteScope) -> Unit,
) {
    val hasBoth = course.hasVideos && course.hasFiles

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            BidiText(
                text = "Clear \"${course.courseName}\"?",
            )
        },
        text = {
            if (hasBoth) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Choose what to delete from this device. You can re-download anytime from Moodle.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(
                        onClick = { onDelete(CourseDeleteScope.VIDEOS_ONLY) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Outlined.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Videos only (${formatStorageBytes(course.videoBytes)})")
                    }
                    OutlinedButton(
                        onClick = { onDelete(CourseDeleteScope.FILES_ONLY) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Files only (${formatStorageBytes(course.fileBytes)})")
                    }
                }
            } else {
                Text(
                    "Remove all offline downloads for this course? This will free ${formatStorageBytes(course.totalBytes)}.",
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onDelete(CourseDeleteScope.ALL) }) {
                Text(
                    text = if (hasBoth) "Delete All (${formatStorageBytes(course.totalBytes)})" else "Delete",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
