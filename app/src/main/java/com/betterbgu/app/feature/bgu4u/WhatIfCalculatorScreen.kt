package com.betterbgu.app.feature.bgu4u

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.bgu4u.Bgu4uSemesterKey
import com.betterbgu.app.core.bgu4u.WhatIfCourseItem
import com.betterbgu.app.core.bgu4u.WhatIfCourseSource
import com.betterbgu.app.core.bgu4u.WhatIfSemesterMetrics
import com.betterbgu.app.core.bgu4u.WhatIfSummaryMetrics
import com.betterbgu.app.core.network.bgu4u.Bgu4uGradeStatus
import com.betterbgu.app.ui.theme.AnimatedDetailPane
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.AppRefreshBox
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.DetailEmptyPlaceholder
import com.betterbgu.app.ui.theme.ListDetailPane
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import com.betterbgu.app.ui.theme.formatLastUpdated
import com.betterbgu.app.ui.theme.rememberCourseAccent
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

/**
 * Full-screen What-If Grade Calculator opened from `More` or `Grades`.
 *
 * Pulls live BGU4U grades and credits, lets students modify existing course grades and נק"ז,
 * add planned courses from the campus-isolated BGU catalog or freely with semester selection,
 * and configure per-course weighted percentage breakdowns (exam, homework, quiz, optional מגן).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatIfCalculatorScreen(
    viewModel: WhatIfCalculatorViewModel,
    onOpenSettings: () -> Unit,
    onNavigateBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val windowLayout = LocalWindowLayoutInfo.current
    val useTwoPane = windowLayout.useTwoPane
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    AppSnackbarEffect(uiState.snackbarEvent, viewModel::consumeSnackbar, snackbarHostState)

    LaunchedEffect(uiState.isInitialLoading, uiState.hasId) {
        if (!uiState.isInitialLoading && uiState.hasId) {
            viewModel.onScreenOpened()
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
                            text = "What-If Calculator",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!uiState.isInitialLoading && uiState.hasId && uiState.lastSyncedAtMs > 0L) {
                            Text(
                                text = "Synced with BGU4U · ${formatLastUpdated(uiState.lastSyncedAtMs, nowMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (uiState.hasId) {
                        IconButton(
                            onClick = { viewModel.refresh() },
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            if (uiState.isInitialLoading) {
                Box(modifier = Modifier.fillMaxSize())
            } else if (useTwoPane) {
                val listWidth = (windowLayout.widthDp * 0.44f).coerceIn(360f, 460f).dp
                ListDetailPane(
                    listWidth = listWidth,
                    listPane = {
                        AppRefreshBox(
                            isRefreshing = uiState.isRefreshing,
                            onRefresh = { viewModel.refresh() },
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            WhatIfCourseListContent(
                                uiState = uiState,
                                onSelectSemester = viewModel::selectSemester,
                                onSelectCourse = viewModel::selectCourse,
                                onOpenAddCourse = viewModel::openAddCourseSheet,
                                onResetAll = viewModel::resetAllSimulations,
                                onRefresh = { viewModel.refresh() },
                                onDismissError = viewModel::dismissError,
                                onDismissIdBanner = viewModel::dismissIdBanner,
                                onOpenSettings = onOpenSettings,
                            )
                        }
                    },
                    detailPane = {
                        val paneKey = when {
                            uiState.isAddSheetOpen -> "ADD_COURSE"
                            uiState.selectedCourse != null -> "EDIT_${uiState.selectedCourse?.id}"
                            else -> "EMPTY"
                        }
                        AnimatedDetailPane(targetKey = paneKey) { _ ->
                            when {
                                uiState.isAddSheetOpen -> {
                                    ReadableWidthContainer(maxWidth = 680.dp) {
                                        WhatIfAddCourseSheetContent(
                                            catalogState = uiState.catalogPicker,
                                            suggestedSemesters = uiState.suggestedSemesters,
                                            onUpdateQuery = viewModel::updateCatalogQuery,
                                            onSelectDepartment = viewModel::selectCatalogDepartment,
                                            onConfirmAdd = viewModel::addCustomCourse,
                                            onDismiss = viewModel::dismissAddCourseSheet,
                                        )
                                    }
                                }
                                uiState.selectedCourse != null -> {
                                    val selected = uiState.selectedCourse!!
                                    ReadableWidthContainer(maxWidth = 680.dp) {
                                        WhatIfCourseEditorContent(
                                            course = selected,
                                            suggestedSemesters = uiState.suggestedSemesters,
                                            onUpdateCredits = { viewModel.updateCourseCredits(selected.id, it) },
                                            onUpdateDirectGrade = { viewModel.updateCourseDirectGrade(selected.id, it) },
                                            onUpdateIncluded = { viewModel.updateCourseIncluded(selected.id, it) },
                                            onSetUseBreakdown = { viewModel.setCourseUseBreakdown(selected.id, it) },
                                            onUpdateComponents = { viewModel.updateCourseComponents(selected.id, it) },
                                            onUpdateCustomMeta = { title, year, sem ->
                                                viewModel.updateCustomCourseMeta(selected.id, title, year, sem)
                                            },
                                            onRevertBgu4u = { viewModel.revertBgu4uCourse(selected.id) },
                                            onDeleteCustom = { viewModel.deleteCustomCourse(selected.id) },
                                        )
                                    }
                                }
                                else -> {
                                    DetailEmptyPlaceholder(
                                        icon = Icons.Outlined.Calculate,
                                        title = "Select a course to simulate",
                                        subtitle = "Tap any course to adjust its grade, credits, or percentage breakdown, or add a new course.",
                                    )
                                }
                            }
                        }
                    },
                )
            } else {
                AppRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = { viewModel.refresh() },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    ReadableWidthContainer(
                        maxWidth = 760.dp,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        WhatIfCourseListContent(
                            uiState = uiState,
                            onSelectSemester = viewModel::selectSemester,
                            onSelectCourse = viewModel::selectCourse,
                            onOpenAddCourse = viewModel::openAddCourseSheet,
                            onResetAll = viewModel::resetAllSimulations,
                            onRefresh = { viewModel.refresh() },
                            onDismissError = viewModel::dismissError,
                            onDismissIdBanner = viewModel::dismissIdBanner,
                            onOpenSettings = onOpenSettings,
                        )
                    }
                }
            }
        }
    }

    // Compact / Medium modal sheets
    if (!useTwoPane) {
        val selectedCourse = uiState.selectedCourse
        if (selectedCourse != null && !uiState.isAddSheetOpen) {
            ModalBottomSheet(
                onDismissRequest = { viewModel.selectCourse(null) },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            ) {
                WhatIfCourseEditorContent(
                    course = selectedCourse,
                    suggestedSemesters = uiState.suggestedSemesters,
                    onUpdateCredits = { viewModel.updateCourseCredits(selectedCourse.id, it) },
                    onUpdateDirectGrade = { viewModel.updateCourseDirectGrade(selectedCourse.id, it) },
                    onUpdateIncluded = { viewModel.updateCourseIncluded(selectedCourse.id, it) },
                    onSetUseBreakdown = { viewModel.setCourseUseBreakdown(selectedCourse.id, it) },
                    onUpdateComponents = { viewModel.updateCourseComponents(selectedCourse.id, it) },
                    onUpdateCustomMeta = { title, year, sem ->
                        viewModel.updateCustomCourseMeta(selectedCourse.id, title, year, sem)
                    },
                    onRevertBgu4u = { viewModel.revertBgu4uCourse(selectedCourse.id) },
                    onDeleteCustom = { viewModel.deleteCustomCourse(selectedCourse.id) },
                    onClose = { viewModel.selectCourse(null) },
                )
            }
        }

        if (uiState.isAddSheetOpen) {
            Dialog(
                onDismissRequest = viewModel::dismissAddCourseSheet,
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false,
                ),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                        .imePadding(),
                ) {
                    ReadableWidthContainer(
                        maxWidth = 680.dp,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        WhatIfAddCourseSheetContent(
                            catalogState = uiState.catalogPicker,
                            suggestedSemesters = uiState.suggestedSemesters,
                            onUpdateQuery = viewModel::updateCatalogQuery,
                            onSelectDepartment = viewModel::selectCatalogDepartment,
                            onConfirmAdd = viewModel::addCustomCourse,
                            onDismiss = viewModel::dismissAddCourseSheet,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WhatIfCourseListContent(
    uiState: WhatIfCalculatorUiState,
    onSelectSemester: (Bgu4uSemesterKey?) -> Unit,
    onSelectCourse: (String) -> Unit,
    onOpenAddCourse: () -> Unit,
    onResetAll: () -> Unit,
    onRefresh: () -> Unit,
    onDismissError: () -> Unit,
    onDismissIdBanner: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            uiState.error?.let { err ->
                item(key = "whatif_error") {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppErrorBanner(
                                error = err,
                                onRetry = onRefresh,
                                onDismiss = onDismissError,
                            )
                            if (uiState.needsCredentialUpdate) {
                                TextButton(onClick = onOpenSettings) {
                                    Text("Update ID in Settings")
                                }
                            }
                        }
                    }
                }
            }

            if (!uiState.hasId && !uiState.idBannerDismissed) {
                item(key = "whatif_connect_id_banner") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Badge,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "חבר תעודת זהות בהגדרות לטעינת ציוני BGU4U אוטומטית, או הוסף קורסים ידנית.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onOpenSettings) {
                                Text("הגדרות")
                            }
                            IconButton(
                                onClick = onDismissIdBanner,
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "הסתר",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Live Simulated GPA Hero Card
            item(key = "whatif_hero") {
                WhatIfGpaHeroCard(
                    summary = uiState.summary,
                    degreeTitle = uiState.degreeTitle,
                    onOpenAddCourse = onOpenAddCourse,
                    onResetAll = onResetAll,
                )
            }

            // Color-only Semester Filter Chips ("הכל" + semesters)
            if (uiState.semesters.isNotEmpty()) {
                item(key = "whatif_semester_chips") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WhatIfChoiceChip(
                            label = "הכל",
                            selected = uiState.selectedSemester == null,
                            onClick = { onSelectSemester(null) },
                        )
                        uiState.semesters.forEach { semKey ->
                            WhatIfChoiceChip(
                                label = semKey.displayLabelHe,
                                selected = uiState.selectedSemester == semKey,
                                onClick = { onSelectSemester(semKey) },
                            )
                        }
                    }
                }
            }

            // Selected Semester Summary Strip
            uiState.selectedSemesterMetrics?.let { semMetrics ->
                item(key = "whatif_sem_strip") {
                    WhatIfSemesterStrip(metrics = semMetrics)
                }
            }

            // Course List or Empty State
            if (uiState.visibleItems.isEmpty()) {
                item(key = "whatif_empty") {
                    WhatIfEmptyStateCard(
                        hasId = uiState.hasId,
                        onOpenAddCourse = onOpenAddCourse,
                        onRefresh = onRefresh,
                    )
                }
            } else {
                items(
                    items = uiState.visibleItems,
                    key = { it.id },
                ) { item ->
                    WhatIfCourseCard(
                        item = item,
                        selected = item.id == uiState.selectedCourseId,
                        onClick = { onSelectCourse(item.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WhatIfGpaHeroCard(
    summary: WhatIfSummaryMetrics,
    degreeTitle: String?,
    onOpenAddCourse: () -> Unit,
    onResetAll: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "ממוצע משוקלל משוער (What-If)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = summary.simulatedGpa?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        summary.gpaDelta?.let { delta ->
                            val (bg, fg, text) = when {
                                abs(delta) < 0.005 -> Triple(
                                    MaterialTheme.colorScheme.surfaceContainer,
                                    MaterialTheme.colorScheme.onSurfaceVariant,
                                    "0.00",
                                )
                                delta > 0.0 -> Triple(
                                    if (isDark) Color(0x2E34D399) else Color(0xFFDCFCE7),
                                    if (isDark) Color(0xFF6EE7B7) else Color(0xFF166534),
                                    String.format(Locale.US, "+%.2f", delta),
                                )
                                else -> Triple(
                                    MaterialTheme.colorScheme.errorContainer,
                                    MaterialTheme.colorScheme.onErrorContainer,
                                    String.format(Locale.US, "%.2f", delta),
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = bg,
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = text,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = fg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onOpenAddCourse),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = "הוסף קורס",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            // Metrics & Explicit Reset Strip
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "רשמי ב-BGU4U",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            val refGpa = summary.officialGpa ?: summary.baselineGpa
                            Text(
                                text = refGpa?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "נק\"ז מחושבות",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "${formatWhatIfCredits(summary.simulatedCredits)} נק\"ז",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            if (abs(summary.creditsDelta) > 0.01) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    val sign = if (summary.creditsDelta > 0) "+" else ""
                                    Text(
                                        text = "($sign${formatWhatIfCredits(summary.creditsDelta)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }

                    if (summary.modifiedCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .clickable(role = Role.Button, onClick = onResetAll),
                        ) {
                            Text(
                                text = "אפס שינויים (${summary.modifiedCount})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            )
                        }
                    } else {
                        Text(
                            text = "ללא שינויים",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (!degreeTitle.isNullOrBlank()) {
                BidiText(
                    text = degreeTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhatIfSemesterStrip(
    metrics: WhatIfSemesterMetrics,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${formatWhatIfCredits(metrics.totalCredits)} נק\"ז · ${metrics.courseCount} קורסים",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (metrics.weightedAverage != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "ממוצע סמסטר משוער:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = String.format(Locale.US, "%.2f", metrics.weightedAverage),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            } else {
                Text(
                    text = "טרם הוזנו ציונים לסמסטר",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhatIfCourseCard(
    item: WhatIfCourseItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val accentColor = item.matchedMoodleCourseId?.let { id ->
        rememberCourseAccent(item.accentColorHex, id)?.accent
    } ?: when (item.source) {
        WhatIfCourseSource.CATALOG -> MaterialTheme.colorScheme.tertiary
        WhatIfCourseSource.FREE -> MaterialTheme.colorScheme.primary
        WhatIfCourseSource.BGU4U -> MaterialTheme.colorScheme.primary
    }

    val cardAlpha = if (item.isIncluded && !item.isSupersededRetake) 1f else 0.56f

    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(cardAlpha)
            .clip(StudyCardShape)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val barWidthPx = 4.dp.toPx()
                    val leftX = if (layoutDirection == LayoutDirection.Rtl) size.width - barWidthPx else 0f
                    drawRect(
                        color = accentColor,
                        topLeft = Offset(leftX, 0f),
                        size = Size(barWidthPx, size.height),
                    )
                }
                .padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BidiText(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (item.isModified) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val metaText = buildString {
                            if (item.courseCode.isNotBlank()) {
                                append(item.courseCode)
                                append(" · ")
                            }
                            append(item.semesterKey.displayLabelHe)
                        }
                        BidiText(
                            text = metaText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        when {
                            item.source == WhatIfCourseSource.CATALOG -> MiniTag(
                                text = "קטלוג",
                                container = MaterialTheme.colorScheme.tertiaryContainer,
                                content = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            item.source == WhatIfCourseSource.FREE -> MiniTag(
                                text = "חופשי",
                                container = MaterialTheme.colorScheme.primaryContainer,
                                content = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            item.originalStatus == Bgu4uGradeStatus.PENDING -> MiniTag(
                                text = "סמסטר נוכחי",
                                container = MaterialTheme.colorScheme.surfaceContainer,
                                content = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!item.isIncluded) {
                            MiniTag(
                                text = "לא כלול",
                                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                                content = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (item.isSupersededRetake) {
                            MiniTag(
                                text = "הוחלף בחוזר",
                                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                                content = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    WhatIfGradeBadge(
                        grade = item.effectiveGrade,
                        originalGrade = if (item.isGradeModified) item.originalGrade else null,
                        status = item.originalStatus,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (item.isCreditsModified && item.originalCredits != null) {
                            Text(
                                text = formatWhatIfCredits(item.originalCredits),
                                style = MaterialTheme.typography.labelSmall,
                                textDecoration = TextDecoration.LineThrough,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "${formatWhatIfCredits(item.credits)} נק\"ז",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (item.isCreditsModified) FontWeight.Bold else FontWeight.Normal,
                            color = if (item.isCreditsModified) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }

            if (item.useBreakdown && item.components.isNotEmpty()) {
                HorizontalDivider(
                    thickness = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val breakdownSummary = item.components.joinToString(" · ") { comp ->
                        "${comp.name} ${formatWhatIfCredits(comp.weightPercent)}%"
                    }
                    BidiText(
                        text = "פירוט %: $breakdownSummary",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    MiniTag(
                        text = "ערוך",
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
internal fun WhatIfGradeBadge(
    grade: Int?,
    originalGrade: Int?,
    status: Bgu4uGradeStatus?,
) {
    val (label, container, content) = when {
        grade != null -> {
            val tone = rememberBgu4uGradeTone(grade.toDouble())
            Triple(grade.toString(), tone.container, tone.content)
        }
        status == Bgu4uGradeStatus.PASS -> {
            val tone = rememberBgu4uGradeTone(95.0)
            Triple("עובר", tone.container, tone.content)
        }
        status == Bgu4uGradeStatus.EXEMPT -> Triple(
            "פטור",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        status == Bgu4uGradeStatus.FAILED -> Triple(
            "נכשל",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        else -> Triple(
            "טרם הוזן",
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = container,
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                if (originalGrade != null && grade != null && originalGrade != grade) {
                    Text(
                        text = originalGrade.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        textDecoration = TextDecoration.LineThrough,
                        color = content.copy(alpha = 0.65f),
                    )
                    Text(
                        text = "→",
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.75f),
                    )
                }
                Text(
                    text = label,
                    style = if (grade != null) {
                        MaterialTheme.typography.titleSmall
                    } else {
                        MaterialTheme.typography.labelSmall
                    },
                    fontWeight = FontWeight.Bold,
                    color = content,
                )
            }
        }
    }
}

@Composable
private fun MiniTag(
    text: String,
    container: Color,
    content: Color,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = container,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun WhatIfEmptyStateCard(
    hasId: Boolean,
    onOpenAddCourse: () -> Unit,
    onRefresh: () -> Unit,
) {
    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Calculate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
            Text(
                text = "אין עדיין קורסים במחשבון",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (hasId) {
                    "רעננו כדי לטעון את ציוני BGU4U שלכם, או הוסיפו קורסים מתוכננים מקטלוג האוניברסיטה."
                } else {
                    "הוסיפו קורסים מקטלוג BGU או קורסים חופשיים כדי לחשב ממוצע משוער."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenAddCourse) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("הוסף קורס")
                }
                if (hasId) {
                    TextButton(onClick = onRefresh) {
                        Text("סנכרן מ-BGU4U")
                    }
                }
            }
        }
    }
}

internal fun formatWhatIfCredits(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}
