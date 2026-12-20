package com.betterbgu.app.feature.exams

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Grading
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.exams.ExamMoedOption
import com.betterbgu.app.core.exams.GezerExamRules
import com.betterbgu.app.core.exams.SemesterGradeSummary
import com.betterbgu.app.ui.theme.AppRefreshBox
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.CourseIconRules
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.StudyIcon
import com.betterbgu.app.ui.theme.StudyTab
import com.betterbgu.app.ui.theme.StudyTabs
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import com.betterbgu.app.ui.theme.formatLastUpdated
import com.betterbgu.app.ui.theme.imageVector
import com.betterbgu.app.ui.theme.rememberCourseAccent
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamsScreen(
    viewModel: ExamsViewModel,
    onOpenCourse: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showExportCalendarSheet by rememberSaveable { mutableStateOf(false) }

    AppSnackbarEffect(uiState.snackbarEvent, viewModel::consumeSnackbar, snackbarHostState)

    LaunchedEffect(uiState.isInitialLoading, uiState.hasGezerId) {
        if (!uiState.isInitialLoading && uiState.hasGezerId) {
            viewModel.onScreenVisible()
        }
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshClock()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
                        .padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Exams",
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (uiState.hasGezerId && uiState.upcomingMoedOptions.isNotEmpty()) {
                        IconButton(onClick = { showExportCalendarSheet = true }) {
                            Icon(
                                imageVector = Icons.Outlined.EventAvailable,
                                contentDescription = "Export exams to calendar",
                            )
                        }
                    }
                    if (uiState.hasGezerId) {
                        IconButton(
                            onClick = viewModel::refresh,
                            enabled = !uiState.isRefreshing,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh exams",
                            )
                        }
                    }
                }
                if (!uiState.isInitialLoading && uiState.hasGezerId) {
                    Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                        StudyTabs {
                            val upcomingLabel = if (uiState.upcomingExams.isNotEmpty()) {
                                "Upcoming (${uiState.upcomingExams.size})"
                            } else {
                                "Upcoming"
                            }
                            StudyTab(
                                label = upcomingLabel,
                                selected = uiState.selectedTab == ExamsTab.UPCOMING,
                                onClick = { viewModel.selectTab(ExamsTab.UPCOMING) },
                            )
                            StudyTab(
                                label = "Grades",
                                selected = uiState.selectedTab == ExamsTab.GRADES,
                                onClick = { viewModel.selectTab(ExamsTab.GRADES) },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (uiState.isInitialLoading) {
                Box(modifier = Modifier.fillMaxSize())
            } else if (!uiState.hasGezerId) {
                GezerIdOnboardingContent(
                    isConnecting = uiState.isConnectingId,
                    errorMessage = uiState.idInputError,
                    onInputChanged = viewModel::clearIdInputError,
                    onConnect = viewModel::connectWithId,
                )
            } else {
                AppRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = viewModel::refresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    ReadableWidthContainer(
                        modifier = Modifier.fillMaxSize(),
                        maxWidth = 760.dp,
                    ) {
                        ExamsTabListContent(
                            uiState = uiState,
                            onDismissError = viewModel::dismissError,
                            onOpenSettings = onOpenSettings,
                            onSelectSemester = viewModel::selectSemester,
                            onToggleShowAllMoeds = viewModel::toggleShowAllMoeds,
                            onOpenCourse = onOpenCourse,
                            onOpenOrDownloadPdf = { exam -> viewModel.openOrDownloadPdf(context, exam) },
                            onAddSingleToCalendar = { exam -> viewModel.addSingleExamToCalendar(context, exam) },
                            onRefresh = viewModel::refresh,
                        )
                    }
                }
            }
        }
    }

    if (showExportCalendarSheet && uiState.upcomingMoedOptions.isNotEmpty()) {
        ExportExamsCalendarSheet(
            options = uiState.upcomingMoedOptions,
            upcomingExams = uiState.upcomingExams.map { it.exam },
            onDismiss = { showExportCalendarSheet = false },
            onExport = { selectedMoeds ->
                showExportCalendarSheet = false
                viewModel.exportSelectedExamsToCalendar(context, selectedMoeds)
            },
        )
    }
}

@Composable
private fun GezerIdOnboardingContent(
    isConnecting: Boolean,
    errorMessage: String?,
    onInputChanged: () -> Unit,
    onConnect: (String) -> Unit,
) {
    var idText by rememberSaveable { mutableStateOf("") }
    val focusManager = LocalFocusManager.current

    ReadableWidthContainer(
        modifier = Modifier.fillMaxSize(),
        maxWidth = 520.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Grading,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Connect BGU Gezer Exams",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "View your upcoming exam schedule, exam & final grades across all semesters, and download scanned exam notebooks.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedTextField(
                value = idText,
                onValueChange = { value ->
                    if (value.length <= 16) {
                        idText = value
                        onInputChanged()
                    }
                },
                label = { Text("Israeli ID / Passport (ת.ז./דרכון)") },
                placeholder = { Text("Enter 9-digit ID or passport") },
                leadingIcon = { Icon(Icons.Outlined.Badge, contentDescription = null) },
                singleLine = true,
                enabled = !isConnecting,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        if (idText.isNotBlank() && !isConnecting) {
                            onConnect(idText)
                        }
                    },
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    BidiText(
                        text = errorMessage.orEmpty(),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Button(
                onClick = {
                    focusManager.clearFocus()
                    onConnect(idText)
                },
                enabled = !isConnecting && idText.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                if (isConnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Connecting to BGU Gezer...")
                } else {
                    Text("Connect & Load Exams", fontWeight = FontWeight.SemiBold)
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Reuses your saved BGU username & password. Your ID is encrypted on-device with Android Keystore (AES-256-GCM) and can be updated or cleared anytime in Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExamsTabListContent(
    uiState: ExamsUiState,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectSemester: (String?) -> Unit,
    onToggleShowAllMoeds: () -> Unit,
    onOpenCourse: (Long) -> Unit,
    onOpenOrDownloadPdf: (ExamRecordEntity) -> Unit,
    onAddSingleToCalendar: (ExamRecordEntity) -> Unit,
    onRefresh: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!uiState.errorMessage.isNullOrBlank()) {
            item(key = "gezer_error") {
                Surface(
                    shape = StudyCardShape,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BidiText(
                                text = uiState.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = onDismissError) {
                                Icon(
                                    imageVector = Icons.Outlined.Clear,
                                    contentDescription = "Dismiss error",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                        if (uiState.needsCredentialUpdate) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = onOpenSettings) {
                                    Text("Update ID or Password")
                                }
                            }
                        }
                    }
                }
            }
        }

        if (uiState.lastSyncedAtMs > 0L) {
            item(key = "last_updated") {
                Text(
                    text = formatLastUpdated(uiState.lastSyncedAtMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        when (uiState.selectedTab) {
            ExamsTab.UPCOMING -> {
                if (uiState.upcomingExams.isEmpty() && !uiState.isRefreshing) {
                    item(key = "upcoming_empty") {
                        EmptyExamsState(
                            title = "No upcoming exams scheduled",
                            subtitle = "Upcoming exam dates from BGU Gezer will appear here automatically.",
                            onRefresh = onRefresh,
                        )
                    }
                } else {
                    items(uiState.upcomingExams, key = { "up_${it.exam.id}" }) { model ->
                        ExamCard(
                            model = model,
                            isUpcomingView = true,
                            onOpenCourse = onOpenCourse,
                            onOpenOrDownloadPdf = { onOpenOrDownloadPdf(model.exam) },
                            onAddSingleToCalendar = { onAddSingleToCalendar(model.exam) },
                        )
                    }
                }
            }

            ExamsTab.GRADES -> {
                if (uiState.semesterTitles.isNotEmpty()) {
                    item(key = "semester_filters") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilterChip(
                                    selected = uiState.selectedSemesterTitle == null,
                                    onClick = { onSelectSemester(null) },
                                    label = { Text("All") },
                                )
                                for (semester in uiState.semesterTitles) {
                                    FilterChip(
                                        selected = uiState.selectedSemesterTitle == semester,
                                        onClick = { onSelectSemester(semester) },
                                        label = {
                                            BidiText(
                                                text = semester.removePrefix("שנה\"ל ").trim(),
                                                maxLines = 1,
                                            )
                                        },
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = uiState.showAllMoeds,
                                    onClick = onToggleShowAllMoeds,
                                    leadingIcon = if (uiState.showAllMoeds) {
                                        {
                                            Icon(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    label = { Text("Show all moeds") },
                                )
                            }
                        }
                    }
                }

                uiState.semesterSummary?.let { summary ->
                    item(key = "semester_summary") {
                        SemesterSummaryCard(summary = summary)
                    }
                }

                if (uiState.gradeExams.isEmpty() && !uiState.isRefreshing) {
                    item(key = "grades_empty") {
                        EmptyExamsState(
                            title = "No exam grades in this view",
                            subtitle = if (!uiState.showAllMoeds) {
                                "Try enabling \"Show all moeds\" or selecting another semester."
                            } else {
                                "Pull down to refresh exam grades from BGU Gezer."
                            },
                            onRefresh = onRefresh,
                        )
                    }
                } else {
                    var lastSemesterHeader: String? = null
                    for (model in uiState.gradeExams) {
                        val showHeader = uiState.selectedSemesterTitle == null &&
                            model.exam.semesterTitle != lastSemesterHeader
                        if (showHeader) {
                            lastSemesterHeader = model.exam.semesterTitle
                            item(key = "sem_hdr_${model.exam.semesterOrder}_${model.exam.semesterTitle}") {
                                BidiText(
                                    text = model.exam.semesterTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp),
                                )
                            }
                        }
                        item(key = "gr_${model.exam.id}") {
                            ExamCard(
                                model = model,
                                isUpcomingView = false,
                                onOpenCourse = onOpenCourse,
                                onOpenOrDownloadPdf = { onOpenOrDownloadPdf(model.exam) },
                                onAddSingleToCalendar = { onAddSingleToCalendar(model.exam) },
                            )
                        }
                    }
                }
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SemesterSummaryCard(summary: SemesterGradeSummary) {
    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                BidiText(
                    text = summary.semesterTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = "${summary.gradedCourseCount} graded final course${if (summary.gradedCourseCount == 1) "" else "s"} · unweighted",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            summary.unweightedAverage?.let { avg ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f", avg),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ExamCard(
    model: ExamCardModel,
    isUpcomingView: Boolean,
    onOpenCourse: (Long) -> Unit,
    onOpenOrDownloadPdf: () -> Unit,
    onAddSingleToCalendar: () -> Unit,
) {
    val exam = model.exam
    val matchedCourse = model.matchedCourse
    val accent = rememberCourseAccent(
        hex = matchedCourse?.accentColorHex,
        courseId = matchedCourse?.id ?: exam.courseNumber.hashCode().toLong(),
    )
    val iconSpec = if (matchedCourse != null) {
        CourseIconRules.resolve(matchedCourse.iconKey, matchedCourse.fullname)
    } else {
        CourseIconRules.resolve(null, exam.courseName)
    }
    val hasCachedPdf = remember(exam.localPdfPath) {
        exam.localPdfPath?.let { path ->
            val f = File(path)
            f.exists() && f.isFile && f.length() >= 5L
        } == true
    }
    val canDownloadPdf = exam.notebookStatus == ExamNotebookStatus.AVAILABLE && !exam.scanInputName.isNullOrBlank()
    val todayDay = GezerExamRules.todayEpochDay()
    val isFutureOrToday = exam.examDateEpochDay != null && exam.examDateEpochDay >= todayDay

    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (accent != null) {
                    Box(
                        modifier = if (matchedCourse != null) {
                            Modifier.clickable { onOpenCourse(matchedCourse.id) }
                        } else {
                            Modifier
                        },
                    ) {
                        StudyIcon(accent = accent) {
                            Icon(
                                imageVector = iconSpec.imageVector(),
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BidiText(
                        text = exam.courseName.ifBlank { exam.courseNumber },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = accent?.container ?: MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            BidiText(
                                text = GezerExamRules.formatMoedDisplay(exam.moed),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = accent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                        if (exam.examDateText.isNotBlank()) {
                            BidiText(
                                text = exam.examDateText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    val metaParts = buildList {
                        if (exam.courseNumber.isNotBlank()) add(exam.courseNumber)
                        if (exam.groupNumber.isNotBlank()) add("Grp ${exam.groupNumber}")
                        if (exam.publishedAtText.isNotBlank() && !isUpcomingView) {
                            add("Published ${exam.publishedAtText.substringBefore(" ")}")
                        }
                    }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Right-aligned countdown pill (Upcoming) or Grade badge (Grades)
                if (isUpcomingView && exam.examDateEpochDay != null) {
                    val diff = exam.examDateEpochDay - todayDay
                    val pillColor = if (diff <= 3L) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    }
                    val pillTextColor = if (diff <= 3L) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = pillColor,
                    ) {
                        Text(
                            text = GezerExamRules.formatCountdownLabel(exam.examDateEpochDay, todayDay),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = pillTextColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                } else if (exam.gradeStatus == ExamGradeStatus.GRADED) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val primaryGrade = exam.finalGradeText ?: exam.examGradeText
                        val primaryLabel = if (exam.finalGradeText != null) "Final" else "Exam"
                        if (primaryGrade != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = primaryGrade,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    Text(
                                        text = primaryLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                    )
                                }
                            }
                        }
                        if (exam.finalGradeText != null && exam.examGradeText != null) {
                            Text(
                                text = "Exam: ${exam.examGradeText}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Status note when ungraded / lecturer viewing
            val statusNote = when {
                !isUpcomingView && exam.gradeStatus == ExamGradeStatus.NOT_REPORTED -> "No grade reported for this moed"
                exam.notebookStatus == ExamNotebookStatus.LECTURER_VIEWING -> exam.notebookStatusText
                else -> null
            }
            if (!statusNote.isNullOrBlank()) {
                BidiText(
                    text = statusNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Action row (Exam PDF download/open, Add to Calendar, Jump to Course)
            val showActions = canDownloadPdf || isFutureOrToday || matchedCourse != null
            if (showActions) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canDownloadPdf) {
                        FilledTonalButton(
                            onClick = onOpenOrDownloadPdf,
                            enabled = !model.isDownloadingPdf,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            if (model.isDownloadingPdf) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Loading PDF...", style = MaterialTheme.typography.labelMedium)
                            } else {
                                Icon(
                                    imageVector = if (hasCachedPdf) Icons.Outlined.PictureAsPdf else Icons.Outlined.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (hasCachedPdf) "Open Exam PDF" else "Exam Scan PDF",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                if (hasCachedPdf) {
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = "Saved offline",
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (isFutureOrToday) {
                        OutlinedButton(
                            onClick = onAddSingleToCalendar,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.EventAvailable,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add to Calendar", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    if (matchedCourse != null) {
                        IconButton(onClick = { onOpenCourse(matchedCourse.id) }) {
                            Icon(
                                imageVector = Icons.Outlined.School,
                                contentDescription = "Open course",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyExamsState(
    title: String,
    subtitle: String,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.Grading,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onRefresh) {
            Text("Refresh from BGU Gezer")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ExportExamsCalendarSheet(
    options: List<ExamMoedOption>,
    upcomingExams: List<ExamRecordEntity>,
    onDismiss: () -> Unit,
    onExport: (Set<String>) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedMoeds by remember(options) {
        mutableStateOf(GezerExamRules.defaultSelectedMoeds(options))
    }
    val selectedCount = remember(upcomingExams, selectedMoeds) {
        GezerExamRules.filterUpcomingBySelectedMoeds(upcomingExams, selectedMoeds).size
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Export Exams to Calendar",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Choose which exam types to include as all-day calendar events (.ics). Unscheduled and past exams are excluded automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = { selectedMoeds = GezerExamRules.defaultSelectedMoeds(options) },
                ) {
                    Text("Moed א' & Quizzes")
                }
                TextButton(
                    onClick = { selectedMoeds = options.map { it.moed }.toSet() },
                ) {
                    Text("Select all")
                }
                if (selectedMoeds.isNotEmpty()) {
                    TextButton(onClick = { selectedMoeds = emptySet() }) {
                        Text("Clear")
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                for (option in options) {
                    val isSelected = option.moed in selectedMoeds
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedMoeds = if (isSelected) {
                                selectedMoeds - option.moed
                            } else {
                                selectedMoeds + option.moed
                            }
                        },
                        leadingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            null
                        },
                        label = {
                            BidiText(
                                text = "${GezerExamRules.formatMoedDisplay(option.moed)} (${option.count})",
                                maxLines = 1,
                            )
                        },
                    )
                }
            }

            Button(
                onClick = { onExport(selectedMoeds) },
                enabled = selectedCount > 0,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Icon(Icons.Outlined.EventAvailable, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (selectedCount == 1) {
                        "Export 1 exam (.ics)"
                    } else {
                        "Export $selectedCount exams (.ics)"
                    },
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
