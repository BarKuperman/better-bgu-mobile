package com.betterbgu.app.feature.coursehub

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.feature.announcements.openAnnouncementLink
import com.betterbgu.app.feature.courses.CourseAccentPickerDialog
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ResolvedCourseAccent
import com.betterbgu.app.ui.theme.formatLastUpdated
import com.betterbgu.app.ui.theme.rememberCourseAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseHubScreen(
    courseId: Long,
    viewModel: CourseHubViewModel,
    onNavigateBack: () -> Unit,
    onOpenSection: (CourseSection) -> Unit,
    onOpenAssignment: (Long) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showAccentPicker by remember { mutableStateOf(false) }

    AppSnackbarEffect(uiState.snackbarMessage, viewModel::consumeSnackbar, snackbarHostState)

    val course = uiState.course
    val courseName = course?.fullname ?: if (uiState.isInitialLoading) "" else "Course"
    val courseAccent = rememberCourseAccent(course?.accentColorHex, course?.id)
    val moodleCourseUrl = course?.viewUrl?.takeIf { it.isNotBlank() }
        ?: "${MoodleHttpClient.BASE_URL}/course/view.php?id=$courseId"

    Scaffold(
        contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        BidiText(
                            text = courseName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!course?.shortname.isNullOrBlank()) {
                            Text(
                                text = course!!.shortname,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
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
                    IconButton(onClick = { showAccentPicker = true }) {
                        Icon(
                            imageVector = Icons.Outlined.Palette,
                            contentDescription = "Course accent color",
                            tint = courseAccent?.accent ?: MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = viewModel::refreshEverything,
                        enabled = !uiState.isRefreshingAll,
                    ) {
                        if (uiState.isRefreshingAll) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh all course sections")
                        }
                    }
                    IconButton(onClick = { openAnnouncementLink(context, moodleCourseUrl) }) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in Moodle")
                    }
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshingAll,
            onRefresh = viewModel::refreshEverything,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (uiState.isInitialLoading) {
                Box(modifier = Modifier.fillMaxSize())
            } else {
                val layoutInfo = com.betterbgu.app.ui.theme.LocalWindowLayoutInfo.current
                val tileCols = com.betterbgu.app.ui.theme.AdaptiveLayoutRules.courseHubTileColumns(layoutInfo.widthDp)
                com.betterbgu.app.ui.theme.ReadableWidthContainer(
                    maxWidth = 900.dp,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!uiState.errorMessage.isNullOrBlank()) {
                            item(key = "error") {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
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
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = viewModel::dismissError) {
                                            Text("Dismiss")
                                        }
                                    }
                                }
                            }
                        }

                        // Course header & at-a-glance summary card
                        item(key = "summary_card") {
                            CourseAtAGlanceCard(
                                courseName = courseName,
                                teachers = course?.teachers.orEmpty(),
                                courseAccent = courseAccent,
                                gradeSummaryText = uiState.gradeSummaryText,
                                nextDue = uiState.nextDueAssignment,
                                lastSyncedAtMs = uiState.lastSyncedAtMs,
                                onOpenGrades = { onOpenSection(CourseSection.GRADES) },
                                onOpenNextDue = { assignId -> onOpenAssignment(assignId) },
                            )
                        }

                        val coursePageTile = uiState.tiles.firstOrNull { it.section == CourseSection.COURSE_PAGE }
                        val gridTiles = uiState.tiles.filterNot { it.section == CourseSection.COURSE_PAGE }

                        // Featured full-width Course Page card above the 2x3 / 3x2 section tile grid
                        if (coursePageTile != null) {
                            item(key = "course_page_banner") {
                                CoursePageBannerCard(
                                    tile = coursePageTile,
                                    courseAccent = courseAccent,
                                    onClick = { onOpenSection(CourseSection.COURSE_PAGE) },
                                )
                            }
                        }

                        // Adaptive 2x3 (Compact) or 3x2 (Medium+) Material 3 tonal tile grid
                        item(key = "section_grid") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                gridTiles.chunked(tileCols).forEach { rowTiles ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        rowTiles.forEach { tile ->
                                            CourseHubTile(
                                                tile = tile,
                                                courseAccent = courseAccent,
                                                onClick = { onOpenSection(tile.section) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(tileCols - rowTiles.size) {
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
        }
    }

    if (showAccentPicker) {
        CourseAccentPickerDialog(
            courseName = courseName,
            initialHex = course?.accentColorHex,
            courseId = course?.id,
            onSave = { hex ->
                showAccentPicker = false
                viewModel.setAccentColor(hex)
            },
            onDismiss = { showAccentPicker = false },
        )
    }
}

@Composable
private fun CourseAtAGlanceCard(
    courseName: String,
    teachers: String,
    courseAccent: ResolvedCourseAccent?,
    gradeSummaryText: String?,
    nextDue: NextDueBannerUi?,
    lastSyncedAtMs: Long,
    onOpenGrades: () -> Unit,
    onOpenNextDue: (Long) -> Unit,
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (courseAccent != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .background(courseAccent.accent),
                )
            }
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        BidiText(
                            text = courseName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (teachers.isNotBlank()) {
                            BidiText(
                                text = teachers,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = if (lastSyncedAtMs > 0L) {
                                "Last synced: ${formatLastUpdated(lastSyncedAtMs)}"
                            } else {
                                "Pull down or tap Refresh to sync all sections"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (!gradeSummaryText.isNullOrBlank()) {
                        Surface(
                            onClick = onOpenGrades,
                            shape = RoundedCornerShape(12.dp),
                            color = courseAccent?.container ?: MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Grade,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                    tint = courseAccent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = gradeSummaryText,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = courseAccent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }

                if (nextDue != null) {
                    val containerColor = when (nextDue.state) {
                        AssignmentDisplayState.OVERDUE -> MaterialTheme.colorScheme.errorContainer
                        AssignmentDisplayState.DUE_SOON -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    }
                    val contentColor = when (nextDue.state) {
                        AssignmentDisplayState.OVERDUE -> MaterialTheme.colorScheme.onErrorContainer
                        AssignmentDisplayState.DUE_SOON -> MaterialTheme.colorScheme.onTertiaryContainer
                        else -> MaterialTheme.colorScheme.onSecondaryContainer
                    }
                    Surface(
                        onClick = { onOpenNextDue(nextDue.assignId) },
                        shape = RoundedCornerShape(14.dp),
                        color = containerColor,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CalendarToday,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = contentColor,
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (nextDue.state == AssignmentDisplayState.OVERDUE) {
                                        "Overdue Assignment"
                                    } else {
                                        "Next Due"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = contentColor.copy(alpha = 0.85f),
                                )
                                BidiText(
                                    text = nextDue.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = contentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${nextDue.dueText} · ${nextDue.countdownText}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = contentColor.copy(alpha = 0.9f),
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = "Open assignment",
                                tint = contentColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseHubTile(
    tile: CourseSectionTileMeta,
    courseAccent: ResolvedCourseAccent?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier.height(124.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = courseAccent?.container ?: MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Box(modifier = Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = tile.section.icon,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = courseAccent?.onContainer ?: MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }

                if (!tile.badgeText.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (tile.isUrgentBadge) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            courseAccent?.container ?: MaterialTheme.colorScheme.primaryContainer
                        },
                    ) {
                        Text(
                            text = tile.badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (tile.isUrgentBadge) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                courseAccent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tile.section.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tile.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CoursePageBannerCard(
    tile: CourseSectionTileMeta,
    courseAccent: ResolvedCourseAccent?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accentColor = courseAccent?.accent ?: MaterialTheme.colorScheme.primary
    val iconContainer = courseAccent?.container ?: MaterialTheme.colorScheme.primaryContainer
    val iconTint = courseAccent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = accentColor.copy(alpha = 0.28f),
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = tile.section.icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = tile.section.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tile.subtitle.ifBlank { "Syllabus, notes, links & activities" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "Open Course Page",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
