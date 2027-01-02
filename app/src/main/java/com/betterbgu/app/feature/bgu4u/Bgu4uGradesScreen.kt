package com.betterbgu.app.feature.bgu4u

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.exams.GezerExamRules
import com.betterbgu.app.feature.exams.GezerIdOnboardingContent
import com.betterbgu.app.ui.theme.AppRefreshBox
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import com.betterbgu.app.ui.theme.formatLastUpdated
import kotlinx.coroutines.delay

/**
 * Standalone BGU4U Grades screen (official transcript GPA, credits, semester courses,
 * official PDF exports, and course grade distributions).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Bgu4uGradesScreen(
    viewModel: Bgu4uViewModel,
    onOpenCourse: (Long) -> Unit,
    onOpenGezerExam: (semesterTitle: String, examId: String) -> Unit,
    onOpenWhatIfCalculator: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onNavigateBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var showTranscriptExportSheet by rememberSaveable { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    AppSnackbarEffect(uiState.snackbarEvent, viewModel::consumeSnackbar, snackbarHostState)

    LaunchedEffect(uiState.isInitialLoading, uiState.hasId) {
        if (!uiState.isInitialLoading) {
            if (uiState.hasId) {
                viewModel.onTabSelected()
            } else {
                viewModel.onDisconnected()
            }
        }
    }

    LaunchedEffect(uiState.lastSyncedAtMs) {
        nowMs = System.currentTimeMillis()
        if (uiState.lastSyncedAtMs <= 0L) return@LaunchedEffect
        while (true) {
            delay(60_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            Column(Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 76.dp)
                        .padding(start = 8.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Grades",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!uiState.isInitialLoading && uiState.hasId && uiState.lastSyncedAtMs > 0L) {
                            Text(
                                text = "Updated ${formatLastUpdated(uiState.lastSyncedAtMs, nowMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (uiState.hasId) {
                        IconButton(onClick = onOpenWhatIfCalculator) {
                            Icon(
                                imageVector = Icons.Outlined.Calculate,
                                contentDescription = "What-If grade calculator",
                            )
                        }
                        IconButton(onClick = { showTranscriptExportSheet = true }) {
                            Icon(
                                imageVector = Icons.Outlined.PictureAsPdf,
                                contentDescription = "Official transcript PDF",
                            )
                        }
                        IconButton(
                            onClick = viewModel::refresh,
                            enabled = !uiState.isRefreshing,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh BGU4U grades",
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        val windowLayout = LocalWindowLayoutInfo.current
        val gridColumns = GezerExamRules.gezerGridColumns(windowLayout.mainTabContentWidthDp)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            if (uiState.isInitialLoading) {
                Box(modifier = Modifier.fillMaxSize())
            } else if (!uiState.hasId) {
                GezerIdOnboardingContent(
                    isConnecting = uiState.isConnectingId,
                    errorMessage = uiState.idInputError,
                    onInputChanged = viewModel::clearIdInputError,
                    onConnect = viewModel::connectWithId,
                    title = "Connect BGU4U Grades",
                    subtitle = "View your official BGU4U GPA, credits, semester grades, grade distributions, and official transcripts.",
                    buttonLabel = "Connect & Load Grades",
                    connectingLabel = "Connecting & loading grades...",
                    icon = Icons.Outlined.Grade,
                )
            } else {
                AppRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = viewModel::refresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Bgu4uGradesContent(
                        uiState = uiState,
                        gridColumns = gridColumns,
                        listState = listState,
                        onSelectSemester = viewModel::selectSemester,
                        onOpenDistribution = viewModel::openDistribution,
                        onOpenGezerExam = onOpenGezerExam,
                        onOpenTranscriptSheet = { showTranscriptExportSheet = true },
                        onOpenCourse = onOpenCourse,
                        onRefresh = viewModel::refresh,
                        onDismissError = viewModel::dismissError,
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
        }
    }

    if (showTranscriptExportSheet) {
        TranscriptExportSheet(
            isExporting = uiState.isExportingTranscript,
            onDismiss = { showTranscriptExportSheet = false },
            onExport = { report, includeMoeds, share ->
                showTranscriptExportSheet = false
                viewModel.exportTranscriptPdf(
                    activityContext = context,
                    report = report,
                    includeMoeds = includeMoeds,
                    share = share,
                )
            },
        )
    }

    uiState.distributionSheet?.let { distSheet ->
        GradeDistributionSheet(
            state = distSheet,
            onDismiss = viewModel::dismissDistribution,
            onSelectCohort = viewModel::selectDistributionCohort,
            onSelectGradeType = viewModel::selectDistributionGradeType,
            onSelectTerm = viewModel::selectDistributionTerm,
            onStepTerm = viewModel::stepDistributionTerm,
            onToggleMultiYearComparison = viewModel::toggleMultiYearComparison,
            onSelectMultiYearCohort = viewModel::selectMultiYearCohort,
            onSelectMultiYearSeason = viewModel::selectMultiYearSeason,
            onSelectMultiYearMetric = viewModel::selectMultiYearMetric,
            onLoadMoreMultiYearTerms = viewModel::loadMoreMultiYearTerms,
            onRefresh = viewModel::refreshDistribution,
            onRetry = viewModel::retryDistribution,
            onOpenOfficialPdf = { viewModel.openRegistrarDistributionPdf(context) },
            onShareImage = { viewModel.shareDistributionImage(context) },
            onShareOfficialPdf = { viewModel.shareRegistrarDistributionPdf(context) },
            onOpenGezerExam = { semesterTitle, examId ->
                viewModel.dismissDistribution()
                onOpenGezerExam(semesterTitle, examId)
            },
        )
    }
}
