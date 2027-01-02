package com.betterbgu.app.feature.coursehub

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Info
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
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.AppRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.feature.announcements.openAnnouncementLink
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.CourseIconOption
import com.betterbgu.app.ui.theme.CourseIconRules
import com.betterbgu.app.ui.theme.ResolvedCourseAccent
import com.betterbgu.app.ui.theme.StudyBannerShape
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.StudyIcon
import com.betterbgu.app.ui.theme.formatLastUpdated
import com.betterbgu.app.ui.theme.imageVector
import com.betterbgu.app.ui.theme.rememberCourseAccent

internal fun Modifier.courseCoverArtwork(accent: Color) = drawWithCache {
    val w = size.width
    val h = size.height
    val backArc = Path().apply {
        moveTo(w * 0.48f, h)
        cubicTo(w * 0.56f, h * 0.38f, w * 0.78f, h * 0.14f, w * 1.06f, h * 0.20f)
        lineTo(w * 1.06f, h)
        close()
    }
    val frontArc = Path().apply {
        moveTo(w * 0.64f, h)
        cubicTo(w * 0.70f, h * 0.56f, w * 0.84f, h * 0.36f, w * 1.06f, h * 0.48f)
        lineTo(w * 1.06f, h)
        close()
    }
    val contourLines = Path().apply {
        repeat(10) { i ->
            val t = i / 9f
            moveTo(w * (0.44f + t * 0.08f), h)
            cubicTo(
                w * (0.58f + t * 0.06f),
                h * (0.18f + t * 0.45f),
                w * (0.80f + t * 0.03f),
                h * (0.04f + t * 0.52f),
                w * 1.04f,
                h * (0.14f + t * 0.50f),
            )
        }
    }
    val stroke = Stroke(width = 0.75.dp.toPx())
    val lineBrush = Brush.horizontalGradient(
        0.42f to Color.Transparent,
        0.72f to accent.copy(alpha = 0.24f),
        1f to accent.copy(alpha = 0.50f),
    )
    onDrawBehind {
        drawPath(backArc, accent.copy(alpha = 0.12f))
        drawPath(frontArc, accent.copy(alpha = 0.18f))
        drawPath(contourLines, lineBrush, style = stroke)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseHubScreen(
    courseId: Long,
    viewModel: CourseHubViewModel,
    onNavigateBack: () -> Unit,
    onOpenSection: (CourseSection) -> Unit,
    onOpenAssignment: (Long) -> Unit,
    onOpenCourseDetails: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(courseId) {
        viewModel.refreshExamsIfStale()
    }
    AppSnackbarEffect(uiState.snackbarMessage, viewModel::consumeSnackbar, snackbarHostState)

    val course = uiState.course
    val courseName = course?.fullname ?: if (uiState.isInitialLoading) "" else "Course"
    val courseAccent = rememberCourseAccent(course?.accentColorHex, course?.id ?: courseId)
    val courseIcon = remember(course?.iconKey, courseName) {
        CourseIconRules.resolve(course?.iconKey, courseName)
    }
    val moodleCourseUrl = course?.viewUrl?.takeIf { it.isNotBlank() }
        ?: "${MoodleHttpClient.BASE_URL}/course/view.php?id=$courseId"

    Scaffold(
        contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onOpenCourseDetails) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "Course details & appearance",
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
        AppRefreshBox(
            isRefreshing = uiState.isRefreshingAll,
            onRefresh = viewModel::refreshEverything,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (uiState.isInitialLoading && uiState.course == null) {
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
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!uiState.errorMessage.isNullOrBlank()) {
                            item(key = "error") {
                                AppErrorBanner(
                                    message = uiState.errorMessage.orEmpty(),
                                    onRetry = viewModel::refreshEverything,
                                    onDismiss = viewModel::dismissError,
                                )
                            }
                        }

                        // Layered course cover banner (no overall course grade)
                        item(key = "cover_banner") {
                            CourseCoverBanner(
                                courseName = courseName,
                                teachers = course?.teachers.orEmpty(),
                                courseAccent = courseAccent,
                                courseIcon = courseIcon,
                                lastSyncedAtMs = uiState.lastSyncedAtMs,
                                isInitialLoading = uiState.isInitialLoading,
                            )
                        }

                        // Dedicated Next assignment shortcut card (7-day overdue cutoff & muted exclusions)
                        uiState.nextDueAssignment?.let { nextDue ->
                            item(key = "next_assignment") {
                                NextAssignmentCard(
                                    nextDue = nextDue,
                                    onClick = { onOpenAssignment(nextDue.assignId) },
                                )
                            }
                        }

                        // Dedicated Next exam shortcut card (Gezer + Mobitti time/room)
                        uiState.nextExam?.let { nextExam ->
                            item(key = "next_exam") {
                                NextExamCard(
                                    nextExam = nextExam,
                                    onClick = { onOpenSection(CourseSection.GRADES) },
                                )
                            }
                        }

                        val coursePageTile = uiState.tiles.firstOrNull { it.section == CourseSection.COURSE_PAGE }
                        val gridTiles = uiState.tiles.filterNot { it.section == CourseSection.COURSE_PAGE }

                        // Featured full-width Course Page row above the 8 section tiles
                        if (coursePageTile != null) {
                            item(key = "course_page_banner") {
                                CoursePageBannerCard(
                                    tile = coursePageTile,
                                    courseAccent = courseAccent,
                                    onClick = { onOpenSection(CourseSection.COURSE_PAGE) },
                                )
                            }
                        }

                        // Adaptive 2-col (Compact) or 3-col (Medium+) section tile grid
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
}

@Composable
private fun CourseCoverBanner(
    courseName: String,
    teachers: String,
    courseAccent: ResolvedCourseAccent?,
    courseIcon: CourseIconOption,
    lastSyncedAtMs: Long,
    isInitialLoading: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.18f
    val accent = courseAccent?.accent ?: scheme.primary
    val base = if (isDark) Color(0xFF101214) else scheme.surfaceContainerLow
    val start = accent.copy(alpha = if (isDark) 0.14f else 0.08f).compositeOver(base)
    val end = accent.copy(alpha = if (isDark) 0.26f else 0.16f).compositeOver(base)

    Surface(
        shape = StudyBannerShape,
        color = start,
        border = BorderStroke(1.dp, accent.copy(alpha = if (isDark) 0.26f else 0.22f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.horizontalGradient(listOf(start, end)))
                .courseCoverArtwork(accent)
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (courseAccent != null) {
                StudyIcon(courseAccent) {
                    Icon(imageVector = courseIcon.imageVector(), contentDescription = null)
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BidiText(
                    text = courseName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (teachers.isNotBlank()) {
                    BidiText(
                        text = teachers,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = when {
                        lastSyncedAtMs > 0L -> "Synced ${formatLastUpdated(lastSyncedAtMs)}"
                        isInitialLoading -> ""
                        else -> "Pull down or tap Refresh to sync all sections"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun NextAssignmentCard(
    nextDue: NextDueBannerUi,
    onClick: () -> Unit,
) {
    val containerColor = when (nextDue.state) {
        AssignmentDisplayState.OVERDUE -> MaterialTheme.colorScheme.errorContainer
        AssignmentDisplayState.DUE_SOON -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = when (nextDue.state) {
        AssignmentDisplayState.OVERDUE -> MaterialTheme.colorScheme.onErrorContainer
        AssignmentDisplayState.DUE_SOON -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val accentTint = when (nextDue.state) {
        AssignmentDisplayState.OVERDUE -> MaterialTheme.colorScheme.onErrorContainer
        AssignmentDisplayState.DUE_SOON -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        onClick = onClick,
        shape = StudyCardShape,
        color = containerColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.CalendarToday,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = accentTint,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (nextDue.state == AssignmentDisplayState.OVERDUE) {
                        "Overdue assignment"
                    } else {
                        "Next assignment"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accentTint,
                )
                BidiText(
                    text = nextDue.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${nextDue.dueText} · ${nextDue.countdownText}",
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.85f),
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "Open assignment",
                tint = contentColor.copy(alpha = 0.8f),
            )
        }
    }
}

@Composable
private fun NextExamCard(
    nextExam: NextExamBannerUi,
    onClick: () -> Unit,
) {
    val containerColor = if (nextExam.isSoon) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = if (nextExam.isSoon) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val accentTint = if (nextExam.isSoon) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.primary
    }

    val titleParts = buildList {
        add(nextExam.moedLabel)
        if (nextExam.dateText.isNotBlank()) add(nextExam.dateText)
        nextExam.timeRange?.let(::add)
    }.joinToString(" · ")

    val detailParts = buildList {
        if (nextExam.countdownText.isNotBlank()) add(nextExam.countdownText)
        nextExam.locationText?.let(::add)
    }.joinToString(" · ")

    Surface(
        onClick = onClick,
        shape = StudyCardShape,
        color = containerColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Event,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = accentTint,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Next exam",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accentTint,
                )
                BidiText(
                    text = titleParts,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (detailParts.isNotBlank()) {
                    BidiText(
                        text = detailParts,
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "Open grades and exams",
                tint = contentColor.copy(alpha = 0.8f),
            )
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
        shape = StudyCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier.heightIn(min = 122.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 122.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = courseAccent?.container ?: MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Box(modifier = Modifier.padding(9.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = tile.section.icon,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = courseAccent?.onContainer ?: MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }

                if (!tile.badgeText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.TopEnd,
                    ) {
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
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = tile.section.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tile.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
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
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tile.subtitle.ifBlank { "Syllabus, notes, links & activities" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
