package com.betterbgu.app.feature.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.database.StreamRole
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.StudyCardShape

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    viewModel: DownloadsViewModel,
    onPlayDownload: (DownloadEntity) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    AppSnackbarEffect(uiState.snackbarMessage, viewModel::consumeSnackbar, snackbarHostState)

    Scaffold(
        contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Downloads", fontWeight = FontWeight.Bold)
                        if (uiState.totalOfflineBytes > 0L) {
                            Text(
                                text = "${formatBytes(uiState.totalOfflineBytes)} saved offline",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        DownloadsTabContent(
            uiState = uiState,
            viewModel = viewModel,
            onPlayDownload = onPlayDownload,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        )
    }
}

@Composable
fun DownloadsTabContent(
    uiState: DownloadsUiState,
    viewModel: DownloadsViewModel,
    onPlayDownload: (DownloadEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val layoutInfo = LocalWindowLayoutInfo.current
    val gridColumns = AdaptiveLayoutRules.downloadsGridColumns(layoutInfo.mainTabContentWidthDp)

    Column(modifier = modifier.fillMaxSize()) {
        // Secondary filter shown only inside Downloads
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val videoCount = uiState.activeQueue.size + uiState.completedByCourse.values.sumOf { it.size }
            val tabs = listOf(
                DownloadsSectionTab.VIDEOS to if (videoCount > 0) "Videos ($videoCount)" else "Videos",
                DownloadsSectionTab.FILES to if (uiState.offlineFileCount > 0) "Files (${uiState.offlineFileCount})" else "Files",
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                tabs.forEachIndexed { index, (tab, label) ->
                    SegmentedButton(
                        selected = uiState.selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        shape = SegmentedButtonDefaults.itemShape(index, tabs.size),
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            if (uiState.totalOfflineBytes > 0L) {
                Text(
                    text = formatBytes(uiState.totalOfflineBytes),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (uiState.isInitialLoading) {
            Box(modifier = Modifier.fillMaxSize())
        } else if (uiState.selectedTab == DownloadsSectionTab.FILES) {
            if (uiState.offlineFilesByCourse.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DownloadForOffline,
                            contentDescription = null,
                            modifier = Modifier.size(52.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "No offline course files yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Open any course's Files tab and tap any PDF, slide deck, or folder to save it offline.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    uiState.offlineFilesByCourse.forEach { (courseName, files) ->
                        item(
                            key = "offline_file_course_$courseName",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            BidiText(
                                text = courseName,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                            )
                        }
                        items(
                            items = files,
                            key = { "offline_file_${it.id}" },
                        ) { file ->
                            com.betterbgu.app.feature.files.CourseFileRowCard(
                                file = file,
                                progress = null,
                                isSelectionMode = false,
                                isSelected = false,
                                nested = false,
                                onClick = { viewModel.openOfflineFile(context, file) },
                                onLongClick = { viewModel.openFileSheet(file.id) },
                                onDownloadClick = { viewModel.openOfflineFile(context, file) },
                                onMoreClick = { viewModel.openFileSheet(file.id) },
                            )
                        }
                    }
                }
            }
        } else {
            val isEmpty = uiState.activeQueue.isEmpty() && uiState.completedByCourse.isEmpty()

            if (isEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DownloadForOffline,
                            contentDescription = null,
                            modifier = Modifier.size(52.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "No offline lectures yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Open any course and tap a lecture menu or long-press to download videos for offline viewing.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (uiState.activeQueue.isNotEmpty()) {
                        item(
                            key = "active_queue_header",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Text(
                                text = "Active Queue (${uiState.activeQueue.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                        items(
                            items = uiState.activeQueue,
                            key = { "active_${it.downloadKey}" },
                            span = { GridItemSpan(maxLineSpan) },
                        ) { item ->
                            ActiveDownloadCard(
                                download = item,
                                onPause = { viewModel.pause(item.downloadKey) },
                                onResumeOrRetry = { viewModel.requestResumeOrRetry(item.downloadKey) },
                                onCancel = { viewModel.cancel(item.downloadKey) },
                            )
                        }
                    }

                    if (uiState.completedByCourse.isNotEmpty()) {
                        item(
                            key = "offline_library_header",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Column {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Offline Library",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(vertical = 4.dp),
                                )
                            }
                        }

                        uiState.completedByCourse.forEach { (courseName, items) ->
                            item(
                                key = "course_group_$courseName",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                BidiText(
                                    text = courseName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                )
                            }
                            items(
                                items = items,
                                key = { "done_${it.downloadKey}" },
                            ) { download ->
                                CompletedDownloadCard(
                                    download = download,
                                    onPlay = { onPlayDownload(download) },
                                    onExport = { viewModel.exportToMovies(download) },
                                    onDelete = { viewModel.deleteCompleted(download.downloadKey) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    uiState.activeFileSheet?.let { file ->
        com.betterbgu.app.feature.files.CourseFileActionSheet(
            file = file,
            onDismiss = viewModel::dismissFileSheet,
            onOpen = { viewModel.openOfflineFile(context, file) },
            onDownload = { viewModel.openOfflineFile(context, file) },
            onShare = { viewModel.shareOfflineFile(context, file) },
            onSaveToDownloads = { viewModel.exportOfflineFileToDownloads(file) },
            onOpenInMoodle = {
                viewModel.dismissFileSheet()
                com.betterbgu.app.feature.files.openUrlInCustomTab(
                    context,
                    file.moduleViewUrl.ifBlank { file.remoteUrl },
                )
            },
            onDeleteOffline = { viewModel.deleteOfflineFile(file) },
        )
    }

    if (uiState.meteredResumePromptKey != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissMeteredPrompt,
            title = { Text("You're on mobile data") },
            text = {
                Text("Wi-Fi-only downloads are enabled in Settings. Download now using mobile data or wait for Wi-Fi?")
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmMeteredResume(true) }) {
                    Text("Download anyway")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.confirmMeteredResume(false) }) {
                    Text("Wait for Wi-Fi")
                }
            },
        )
    }
}

@Composable
private fun ActiveDownloadCard(
    download: DownloadEntity,
    onPause: () -> Unit,
    onResumeOrRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    val roleBadge = if (download.streamRole == StreamRole.DUAL) "Cam 2" else "Main"
    val statusText = when (download.status) {
        DownloadStatus.DOWNLOADING -> {
            if (download.totalBytes > 0L) {
                "${formatBytes(download.bytesDownloaded)} / ${formatBytes(download.totalBytes)} (${(download.progressFraction * 100).toInt()}%)"
            } else {
                "${formatBytes(download.bytesDownloaded)} downloaded"
            }
        }
        DownloadStatus.QUEUED -> if (download.allowMetered) "Queued..." else "Waiting for Wi-Fi..."
        DownloadStatus.PAUSED -> "Paused (${formatBytes(download.bytesDownloaded)})"
        DownloadStatus.FAILED -> download.errorMessage ?: "Failed"
        else -> download.status
    }

    Card(
        shape = StudyCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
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
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    BidiText(
                        text = download.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    BidiText(
                        text = "${download.courseName} · $roleBadge",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (download.status) {
                        DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                            IconButton(onClick = onPause) {
                                Icon(Icons.Outlined.Pause, contentDescription = "Pause")
                            }
                        }
                        DownloadStatus.PAUSED -> {
                            IconButton(onClick = onResumeOrRetry) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = "Resume")
                            }
                        }
                        DownloadStatus.FAILED -> {
                            IconButton(onClick = onResumeOrRetry) {
                                Icon(Icons.Outlined.Refresh, contentDescription = "Retry")
                            }
                        }
                    }
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Outlined.Close, contentDescription = "Cancel")
                    }
                }
            }

            if (download.status == DownloadStatus.DOWNLOADING && download.totalBytes <= 0L) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
            } else {
                LinearProgressIndicator(
                    progress = { download.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
            }

            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = if (download.status == DownloadStatus.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun CompletedDownloadCard(
    download: DownloadEntity,
    onPlay: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val sizeText = formatBytes(download.totalBytes.coerceAtLeast(download.bytesDownloaded))
    val roleLabel = if (download.streamRole == StreamRole.DUAL) "Secondary Cam" else "Main Video"

    Card(
        onClick = onPlay,
        shape = StudyCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = "Play offline",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                BidiText(
                    text = download.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$roleLabel · $sizeText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            IconButton(onClick = onExport) {
                Icon(Icons.Outlined.FileUpload, contentDescription = "Export MP4 to Movies")
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete offline copy",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format("%.2f GB", mb / 1024.0)
    } else {
        String.format("%.1f MB", mb)
    }
}
