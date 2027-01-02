package com.betterbgu.app.feature.coursehub

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.outlined.KeyboardDoubleArrowRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.ui.theme.AppMotion
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.formatLastUpdated
import com.betterbgu.app.ui.theme.rememberCourseAccent

/**
 * Persistent left-hand Course Workspace panel for `Expanded` (>= 840dp) tablets.
 * Supports full mode (260dp) and collapsed icon-rail mode (72dp) with smooth width animation.
 */
@Composable
fun CourseSidebar(
    courseId: Long,
    hubState: CourseHubUiState,
    activeSection: CourseSection,
    isCollapsed: Boolean,
    onToggleCollapsed: () -> Unit,
    onNavigateBack: () -> Unit,
    onSelectSection: (CourseSection) -> Unit,
    onOpenNextDueAssignment: (Long) -> Unit,
    onOpenCourseDetails: () -> Unit,
    onRefreshAll: () -> Unit,
    onOpenInMoodle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sidebarWidth by animateDpAsState(
        targetValue = if (isCollapsed) 72.dp else 260.dp,
        animationSpec = tween(durationMillis = AppMotion.SIDEBAR_WIDTH_MS, easing = AppMotion.StandardEasing),
        label = "course_sidebar_width",
    )
    val course = hubState.course
    val courseName = course?.fullname ?: if (hubState.isInitialLoading) "" else "Course"
    val courseAccent = rememberCourseAccent(course?.accentColorHex, course?.id ?: courseId)

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .width(sidebarWidth)
            .fillMaxHeight()
            .clipToBounds(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .statusBarsPadding()
                .windowInsetsPadding(
                    WindowInsets.systemBars
                        .union(WindowInsets.tappableElement)
                        .only(WindowInsetsSides.Bottom),
                ),
        ) {
            if (courseAccent != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(courseAccent.accent),
                )
            }

            Crossfade(
                targetState = isCollapsed,
                animationSpec = tween(durationMillis = AppMotion.STANDARD_FADE_MS),
                label = "course_sidebar_content",
            ) { collapsed ->
                if (collapsed) {
                    CollapsedCourseSidebarContent(
                        hubState = hubState,
                        activeSection = activeSection,
                        accentContainer = courseAccent?.container,
                        accentOnContainer = courseAccent?.onContainer,
                        onNavigateBack = onNavigateBack,
                        onExpand = onToggleCollapsed,
                        onSelectSection = onSelectSection,
                        onRefreshAll = onRefreshAll,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .requiredWidth(260.dp),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        ExpandedCourseSidebarContent(
                            hubState = hubState,
                            courseName = courseName,
                            teachers = course?.teachers,
                            activeSection = activeSection,
                            courseAccent = courseAccent,
                            onNavigateBack = onNavigateBack,
                            onCollapse = onToggleCollapsed,
                            onSelectSection = onSelectSection,
                            onOpenNextDueAssignment = onOpenNextDueAssignment,
                            onOpenCourseDetails = onOpenCourseDetails,
                            onRefreshAll = onRefreshAll,
                            onOpenInMoodle = onOpenInMoodle,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsedCourseSidebarContent(
    hubState: CourseHubUiState,
    activeSection: CourseSection,
    accentContainer: androidx.compose.ui.graphics.Color?,
    accentOnContainer: androidx.compose.ui.graphics.Color?,
    onNavigateBack: () -> Unit,
    onExpand: () -> Unit,
    onSelectSection: (CourseSection) -> Unit,
    onRefreshAll: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(onClick = onNavigateBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back to courses",
            )
        }
        IconButton(onClick = onExpand) {
            Icon(
                imageVector = Icons.Outlined.KeyboardDoubleArrowRight,
                contentDescription = "Expand course sidebar",
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )

        hubState.tiles.forEach { tile ->
            val selected = tile.section == activeSection
            val bg = when {
                selected && accentContainer != null -> accentContainer
                selected -> MaterialTheme.colorScheme.secondaryContainer
                else -> androidx.compose.ui.graphics.Color.Transparent
            }
            val fg = when {
                selected && accentOnContainer != null -> accentOnContainer
                selected -> MaterialTheme.colorScheme.onSecondaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bg)
                    .clickable { onSelectSection(tile.section) },
                contentAlignment = Alignment.Center,
            ) {
                BadgedBox(
                    badge = {
                        if (!tile.badgeText.isNullOrBlank()) {
                            Badge(
                                containerColor = if (tile.isUrgentBadge) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                        }
                    },
                ) {
                    Icon(
                        imageVector = tile.section.icon,
                        contentDescription = tile.section.label,
                        tint = fg,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        IconButton(
            onClick = onRefreshAll,
            enabled = !hubState.isRefreshingAll,
        ) {
            if (hubState.isRefreshingAll) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "Refresh all course sections",
                )
            }
        }
    }
}

@Composable
private fun ExpandedCourseSidebarContent(
    hubState: CourseHubUiState,
    courseName: String,
    teachers: String?,
    activeSection: CourseSection,
    courseAccent: com.betterbgu.app.ui.theme.ResolvedCourseAccent?,
    onNavigateBack: () -> Unit,
    onCollapse: () -> Unit,
    onSelectSection: (CourseSection) -> Unit,
    onOpenNextDueAssignment: (Long) -> Unit,
    onOpenCourseDetails: () -> Unit,
    onRefreshAll: () -> Unit,
    onOpenInMoodle: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Top action bar: Back + Details + Refresh + Moodle + Collapse
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back to courses",
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(
                onClick = onOpenCourseDetails,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = "Course details & appearance",
                    modifier = Modifier.size(19.dp),
                )
            }
            IconButton(
                onClick = onRefreshAll,
                enabled = !hubState.isRefreshingAll,
                modifier = Modifier.size(36.dp),
            ) {
                if (hubState.isRefreshingAll) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh all course sections",
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            IconButton(
                onClick = onOpenInMoodle,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = "Open in Moodle",
                    modifier = Modifier.size(19.dp),
                )
            }
            IconButton(
                onClick = onCollapse,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.KeyboardDoubleArrowLeft,
                    contentDescription = "Collapse sidebar",
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        // Course title & lecturers (no overall course grade)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BidiText(
                text = courseName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!teachers.isNullOrBlank()) {
                BidiText(
                    text = teachers,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Compact Next assignment banner
        hubState.nextDueAssignment?.let { nextDue ->
            val isUrgent = nextDue.state == AssignmentDisplayState.OVERDUE ||
                nextDue.state == AssignmentDisplayState.DUE_SOON
            Surface(
                onClick = { onOpenNextDueAssignment(nextDue.assignId) },
                shape = RoundedCornerShape(14.dp),
                color = if (isUrgent) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarToday,
                        contentDescription = null,
                        tint = if (isUrgent) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(16.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (nextDue.state == AssignmentDisplayState.OVERDUE) {
                                "Overdue · ${nextDue.countdownText}"
                            } else {
                                "Next assignment · ${nextDue.countdownText}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isUrgent) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        BidiText(
                            text = nextDue.name,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = if (isUrgent) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Compact Next exam banner
        hubState.nextExam?.let { nextExam ->
            val subtitle = buildList {
                add(nextExam.moedLabel)
                if (nextExam.dateText.isNotBlank()) add(nextExam.dateText)
                nextExam.timeRange?.let(::add)
            }.joinToString(" · ")
            Surface(
                onClick = { onSelectSection(CourseSection.GRADES) },
                shape = RoundedCornerShape(14.dp),
                color = if (nextExam.isSoon) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Event,
                        contentDescription = null,
                        tint = if (nextExam.isSoon) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(16.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (nextExam.countdownText.isNotBlank()) {
                                "Next exam · ${nextExam.countdownText}"
                            } else {
                                "Next exam"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (nextExam.isSoon) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        BidiText(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = if (nextExam.isSoon) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 2.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )

        // All 9 course sections
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            hubState.tiles.forEach { tile ->
                val selected = tile.section == activeSection
                val containerColor = when {
                    selected && courseAccent != null -> courseAccent.container
                    selected -> MaterialTheme.colorScheme.secondaryContainer
                    else -> androidx.compose.ui.graphics.Color.Transparent
                }
                val contentColor = when {
                    selected && courseAccent != null -> courseAccent.onContainer
                    selected -> MaterialTheme.colorScheme.onSecondaryContainer
                    else -> MaterialTheme.colorScheme.onSurface
                }

                Surface(
                    onClick = { onSelectSection(tile.section) },
                    shape = RoundedCornerShape(14.dp),
                    color = containerColor,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = tile.section.icon,
                            contentDescription = null,
                            tint = if (selected) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tile.section.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (tile.subtitle.isNotBlank()) {
                                Text(
                                    text = tile.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) {
                                        contentColor.copy(alpha = 0.8f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (!tile.badgeText.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (tile.isUrgentBadge) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                },
                                modifier = Modifier.widthIn(max = 96.dp),
                            ) {
                                Text(
                                    text = tile.badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (tile.isUrgentBadge) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        if (hubState.lastSyncedAtMs > 0L) {
            Text(
                text = "Synced ${formatLastUpdated(hubState.lastSyncedAtMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}
