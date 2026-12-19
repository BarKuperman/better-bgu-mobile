package com.betterbgu.app.feature.saved

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.database.WatchlistVideoItem
import com.betterbgu.app.feature.downloads.DownloadsTabContent
import com.betterbgu.app.feature.downloads.DownloadsViewModel
import com.betterbgu.app.feature.watchlist.WatchlistTabContent
import com.betterbgu.app.feature.watchlist.WatchlistViewModel
import com.betterbgu.app.ui.theme.AppMotion
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.StudyTab
import com.betterbgu.app.ui.theme.StudyTabs
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets

enum class SavedTab {
    WATCHLIST,
    DOWNLOADS,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedScreen(
    watchlistViewModel: WatchlistViewModel,
    downloadsViewModel: DownloadsViewModel,
    onPlayWatchlistVideo: (WatchlistVideoItem) -> Unit,
    onPlayDownload: (DownloadEntity) -> Unit,
) {
    val watchlistState by watchlistViewModel.uiState.collectAsStateWithLifecycle()
    val downloadsState by downloadsViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by rememberSaveable { mutableStateOf(SavedTab.WATCHLIST) }
    val saveableStateHolder = rememberSaveableStateHolder()

    AppSnackbarEffect(watchlistState.snackbarEvent, watchlistViewModel::consumeSnackbar, snackbarHostState)
    AppSnackbarEffect(downloadsState.snackbarMessage, downloadsViewModel::consumeSnackbar, snackbarHostState)

    val offlineLectureIds = remember(downloadsState.completedByCourse) {
        downloadsState.completedByCourse.values
            .asSequence()
            .flatten()
            .map { it.lectureId }
            .toSet()
    }

    val totalDownloadsCount = downloadsState.activeQueue.size +
        downloadsState.completedByCourse.values.sumOf { it.size } +
        downloadsState.offlineFileCount

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            Column(Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 76.dp)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Saved",
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    StudyTabs {
                        val watchlistLabel = if (watchlistState.totalCount > 0) {
                            "Watchlist (${watchlistState.totalCount})"
                        } else {
                            "Watchlist"
                        }
                        val downloadsLabel = if (totalDownloadsCount > 0) {
                            "Downloads ($totalDownloadsCount)"
                        } else {
                            "Downloads"
                        }
                        StudyTab(
                            label = watchlistLabel,
                            selected = selectedTab == SavedTab.WATCHLIST,
                            onClick = { selectedTab = SavedTab.WATCHLIST },
                        )
                        StudyTab(
                            label = downloadsLabel,
                            selected = selectedTab == SavedTab.DOWNLOADS,
                            onClick = { selectedTab = SavedTab.DOWNLOADS },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Crossfade(
            targetState = selectedTab,
            animationSpec = tween(AppMotion.STANDARD_FADE_MS),
            label = "saved_tab_crossfade",
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) { tab ->
            saveableStateHolder.SaveableStateProvider(key = tab.name) {
                when (tab) {
                    SavedTab.WATCHLIST -> {
                        WatchlistTabContent(
                            uiState = watchlistState,
                            offlineLectureIds = offlineLectureIds,
                            onSelectCourse = watchlistViewModel::selectCourse,
                            onPlayVideo = onPlayWatchlistVideo,
                            onMarkWatched = watchlistViewModel::markWatched,
                            onRemoveFromWatchlist = watchlistViewModel::removeFromWatchlist,
                        )
                    }
                    SavedTab.DOWNLOADS -> {
                        DownloadsTabContent(
                            uiState = downloadsState,
                            viewModel = downloadsViewModel,
                            onPlayDownload = onPlayDownload,
                        )
                    }
                }
            }
        }
    }
}
