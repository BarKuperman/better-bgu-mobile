package com.betterbgu.app.feature.syllabus

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.betterbgu.app.core.network.ParsedCourseSyllabus
import com.betterbgu.app.core.network.SyllabusBibliographyItem
import com.betterbgu.app.core.network.SyllabusLanguageOption
import com.betterbgu.app.core.network.SyllabusSectionBlock
import com.betterbgu.app.core.security.ExternalLinkOpener
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.AppErrorState
import com.betterbgu.app.ui.theme.AppRefreshBox
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.formatLastUpdated
import com.betterbgu.app.ui.theme.rememberCourseAccent
import kotlinx.coroutines.launch

private val EvaluationSegmentPalette = listOf(
    Color(0xFFE05252),
    Color(0xFFF59E0B),
    Color(0xFF3B82F6),
    Color(0xFF10B981),
    Color(0xFF8B5CF6),
    Color(0xFF06B6D4),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseSyllabusContent(
    uiState: CourseSyllabusUiState,
    moodleFallbackUrl: String,
    onRefresh: () -> Unit,
    onSelectLanguage: (Int) -> Unit,
    onSelectStaffGroup: (String) -> Unit,
    onShowSnackbar: (String) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val courseAccent = rememberCourseAccent(uiState.courseAccentColorHex, uiState.courseId)
    val openInMoodleUrl = uiState.syllabusUrl?.takeIf { it.isNotBlank() } ?: moodleFallbackUrl

    AppRefreshBox(
        isRefreshing = uiState.isRefreshing || uiState.isSwitchingLanguage,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        if (uiState.isInitialLoading) {
            Box(modifier = Modifier.fillMaxSize())
        } else {
            ReadableWidthContainer(
                maxWidth = 860.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                val syllabus = uiState.syllabus
                when {
                    syllabus == null && uiState.isNotPublished -> {
                        SyllabusNotPublishedState(
                            lastCheckedMs = uiState.lastUpdatedMs,
                            errorMessage = uiState.errorMessage,
                            onRefresh = onRefresh,
                            onDismissError = onDismissError,
                            onOpenInMoodle = {
                                ExternalLinkOpener.openWebUrl(context, moodleFallbackUrl)
                            },
                        )
                    }

                    syllabus == null && !uiState.errorMessage.isNullOrBlank() && !uiState.isRefreshing -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppErrorState(
                                message = uiState.errorMessage,
                                onRetry = onRefresh,
                                secondaryActionLabel = "Open in Moodle",
                                onSecondaryAction = {
                                    ExternalLinkOpener.openWebUrl(context, openInMoodleUrl)
                                },
                            )
                        }
                    }

                    syllabus == null -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(24.dp),
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = "Loading course syllabus…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    else -> {
                        SyllabusBodyList(
                            syllabus = syllabus,
                            uiState = uiState,
                            accentColor = courseAccent?.accent ?: MaterialTheme.colorScheme.primary,
                            accentContainer = courseAccent?.container ?: MaterialTheme.colorScheme.primaryContainer,
                            accentOnContainer = courseAccent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer,
                            onRefresh = onRefresh,
                            onSelectLanguage = onSelectLanguage,
                            onSelectStaffGroup = onSelectStaffGroup,
                            onOpenUrl = { url -> ExternalLinkOpener.openContentLink(context, url) },
                            onCopyEmail = { email ->
                                copyTextToClipboard(context, "Email", email)
                                onShowSnackbar("Copied $email")
                            },
                            onDismissError = onDismissError,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SyllabusBodyList(
    syllabus: ParsedCourseSyllabus,
    uiState: CourseSyllabusUiState,
    accentColor: Color,
    accentContainer: Color,
    accentOnContainer: Color,
    onRefresh: () -> Unit,
    onSelectLanguage: (Int) -> Unit,
    onSelectStaffGroup: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyEmail: (String) -> Unit,
    onDismissError: () -> Unit,
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val anchors = remember(syllabus.blocks) { SyllabusRules.buildSectionAnchors(syllabus.blocks) }
    val hasErrorBanner = !uiState.errorMessage.isNullOrBlank()
    val headerItemsCount = (if (hasErrorBanner) 1 else 0) + 1 + (if (anchors.size >= 2) 1 else 0)

    androidx.compose.runtime.LaunchedEffect(uiState.errorMessage) {
        if (!uiState.errorMessage.isNullOrBlank()) {
            listState.animateScrollToItem(0)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (hasErrorBanner) {
            item(key = "syllabus_error") {
                AppErrorBanner(
                    message = uiState.errorMessage.orEmpty(),
                    onRetry = onRefresh,
                    onDismiss = onDismissError,
                )
            }
        }

        item(key = "syllabus_hero") {
            SyllabusHeroCard(
                syllabus = syllabus,
                availableLanguages = uiState.availableLanguages,
                activeLanguageState = uiState.activeLanguageState,
                lastUpdatedMs = uiState.lastUpdatedMs,
                isBusy = uiState.isRefreshing || uiState.isSwitchingLanguage,
                accentContainer = accentContainer,
                accentOnContainer = accentOnContainer,
                onSelectLanguage = onSelectLanguage,
            )
        }

        if (anchors.size >= 2) {
            item(key = "syllabus_quick_jump") {
                val jumpDirection = if (syllabus.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                CompositionLocalProvider(LocalLayoutDirection provides jumpDirection) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        anchors.forEach { anchor ->
                            Surface(
                                onClick = {
                                    coroutineScope.launch {
                                        listState.animateScrollToItem(headerItemsCount + anchor.blockIndex)
                                    }
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                ),
                            ) {
                                BidiText(
                                    text = anchor.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        syllabus.blocks.forEachIndexed { idx, block ->
            item(key = "syllabus_block_${idx}_${block.type}_${block.order}") {
                val blockDirection = if (syllabus.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                CompositionLocalProvider(LocalLayoutDirection provides blockDirection) {
                    SyllabusSectionCard(
                        block = block,
                        syllabus = syllabus,
                        selectedStaffGroup = uiState.selectedStaffGroup,
                        accentColor = accentColor,
                        accentContainer = accentContainer,
                        accentOnContainer = accentOnContainer,
                        onSelectStaffGroup = onSelectStaffGroup,
                        onOpenUrl = onOpenUrl,
                        onCopyEmail = onCopyEmail,
                    )
                }
            }
        }

        item(key = "syllabus_bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SyllabusHeroCard(
    syllabus: ParsedCourseSyllabus,
    availableLanguages: List<SyllabusLanguageOption>,
    activeLanguageState: Int,
    lastUpdatedMs: Long,
    isBusy: Boolean,
    accentContainer: Color,
    accentOnContainer: Color,
    onSelectLanguage: (Int) -> Unit,
) {
    val contentDirection = if (syllabus.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    val titleAlign = if (syllabus.isRtl) TextAlign.Right else TextAlign.Left

    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides contentDirection) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    BidiText(
                        text = syllabus.title.ifBlank { "Course Syllabus" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = titleAlign,
                        modifier = Modifier.weight(1f),
                    )

                    if (availableLanguages.size >= 2) {
                        // Keep pill order stable in LTR so switching languages never swaps or jumps the toggle buttons.
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Row(
                                    modifier = Modifier.padding(3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    availableLanguages.forEach { option ->
                                        val selected = option.state == activeLanguageState
                                        Surface(
                                            onClick = { if (!isBusy) onSelectLanguage(option.state) },
                                            shape = RoundedCornerShape(999.dp),
                                            color = if (selected) accentContainer else Color.Transparent,
                                        ) {
                                            Text(
                                                text = SyllabusRules.formatLanguageShortLabel(option.state, option.label),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false,
                                                color = if (selected) {
                                                    accentOnContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val metaChips = buildList {
                    if (syllabus.courseNumber.isNotBlank()) add(syllabus.courseNumber)
                    val termLabel = listOf(syllabus.semester, syllabus.academicYear)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    if (termLabel.isNotBlank()) add(termLabel)
                    if (syllabus.foreignYear.isNotBlank() && syllabus.foreignYear != syllabus.academicYear) {
                        add(syllabus.foreignYear)
                    }
                    if (syllabus.degreeLevel.isNotBlank()) add(syllabus.degreeLevel)
                }
                if (metaChips.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        metaChips.forEach { chip ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                BidiText(
                                    text = chip,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (lastUpdatedMs > 0L) {
                            "Updated ${formatLastUpdated(lastUpdatedMs)}"
                        } else {
                            "Not synced yet"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "Manual refresh",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                )
            }
        }
    }
}

@Composable
private fun SyllabusSectionCard(
    block: SyllabusSectionBlock,
    syllabus: ParsedCourseSyllabus,
    selectedStaffGroup: String,
    accentColor: Color,
    accentContainer: Color,
    accentOnContainer: Color,
    onSelectStaffGroup: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyEmail: (String) -> Unit,
) {
    val primaryAlign = if (syllabus.isRtl) TextAlign.Right else TextAlign.Left

    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(accentColor),
                    )
                    BidiText(
                        text = block.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = primaryAlign,
                    )
                }
                when (block.type) {
                    "manner_sessment" -> {
                        block.evaluationTotalWeight?.takeIf { it > 0 }?.let { total ->
                            MetaPill(text = "$total%")
                        }
                    }
                    "study_subject" -> {
                        if (block.outlineRows.isNotEmpty()) {
                            MetaPill(text = "${block.outlineRows.size}")
                        }
                    }
                }
            }

            when (block.type) {
                "course_info" -> CourseInfoBlockBody(
                    block = block,
                    syllabus = syllabus,
                    accentColor = accentColor,
                )

                "course_staff" -> CourseStaffBlockBody(
                    block = block,
                    isRtl = syllabus.isRtl,
                    selectedStaffGroup = selectedStaffGroup,
                    accentColor = accentColor,
                    accentContainer = accentContainer,
                    accentOnContainer = accentOnContainer,
                    onSelectStaffGroup = onSelectStaffGroup,
                    onOpenUrl = onOpenUrl,
                    onCopyEmail = onCopyEmail,
                )

                "manner_sessment" -> EvaluationBlockBody(block = block, isRtl = syllabus.isRtl)

                "study_subject" -> OutlineBlockBody(
                    block = block,
                    isRtl = syllabus.isRtl,
                    accentContainer = accentContainer,
                    accentOnContainer = accentOnContainer,
                )

                "bibliography" -> BibliographyBlockBody(
                    items = block.bibliographyItems,
                    isRtl = syllabus.isRtl,
                    accentColor = accentColor,
                    onOpenUrl = onOpenUrl,
                )

                else -> {
                    if (block.numberedItems.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            block.numberedItems.forEachIndexed { idx, item ->
                                NumberedItemRow(
                                    indexLabel = "${idx + 1}",
                                    text = item,
                                    textAlign = primaryAlign,
                                    accentContainer = accentContainer,
                                    accentOnContainer = accentOnContainer,
                                )
                            }
                        }
                    }
                    if (!block.textBody.isNullOrBlank()) {
                        BidiText(
                            text = block.textBody,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = primaryAlign,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseInfoBlockBody(
    block: SyllabusSectionBlock,
    syllabus: ParsedCourseSyllabus,
    accentColor: Color,
) {
    val metricKeys = setOf("credits", "practice_hours", "passing_grade", "ects")
    val metrics = buildList {
        val byKey = block.details.associateBy { it.key }
        fun addMetric(key: String, fallbackVal: String, fallbackLabel: String) {
            val field = byKey[key]
            val value = field?.values?.firstOrNull()?.takeIf { it.isNotBlank() } ?: fallbackVal
            if (value.isNotBlank()) {
                add(value to (field?.label?.takeIf { it.isNotBlank() } ?: fallbackLabel))
            }
        }
        addMetric("credits", syllabus.credits, "Credits")
        addMetric("practice_hours", syllabus.hours, "Hours")
        addMetric("passing_grade", syllabus.passingGrade, "Pass")
        addMetric("ects", syllabus.ects, "ECTS")
    }

    if (metrics.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            metrics.forEach { (value, label) ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 76.dp),
                ) {
                    // Top-aligned so all 4 metric numbers sit on the exact same horizontal line
                    // even when labels wrap onto 2 lines (e.g. "Passing grade" / "נקודות זכות").
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Top,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                    ) {
                        BidiText(
                            text = value,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        BidiText(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 14.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    val remaining = block.details.filterNot { it.key in metricKeys }
    // Both columns read in the syllabus language direction (Left in English, Right in Hebrew);
    // LocalLayoutDirection places the label column on the right in Hebrew and on the left in English.
    val rowAlign = if (syllabus.isRtl) TextAlign.Right else TextAlign.Left
    if (remaining.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            remaining.forEachIndexed { idx, field ->
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    BidiText(
                        text = field.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = rowAlign,
                        modifier = Modifier.weight(0.38f),
                    )
                    Column(
                        modifier = Modifier.weight(0.62f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        field.values.forEach { v ->
                            BidiText(
                                text = v,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = rowAlign,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CourseStaffBlockBody(
    block: SyllabusSectionBlock,
    isRtl: Boolean,
    selectedStaffGroup: String,
    accentColor: Color,
    accentContainer: Color,
    accentOnContainer: Color,
    onSelectStaffGroup: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyEmail: (String) -> Unit,
) {
    val groupOptions = remember(block.staffGroupOptions, block.staffSessions) {
        SyllabusRules.resolveStaffGroupOptions(block.staffGroupOptions, block.staffSessions)
    }
    val groupedStaff = remember(block.staffSessions, selectedStaffGroup) {
        val filtered = SyllabusRules.filterStaffSessions(block.staffSessions, selectedStaffGroup)
        SyllabusRules.groupStaffByInstructor(filtered)
    }

    if (groupOptions.size >= 3) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            groupOptions.forEach { opt ->
                FilterChip(
                    selected = opt.value == selectedStaffGroup,
                    onClick = { onSelectStaffGroup(opt.value) },
                    label = { BidiText(text = opt.label, style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        groupedStaff.forEach { member ->
            StaffMemberCard(
                member = member,
                isRtl = isRtl,
                accentColor = accentColor,
                accentContainer = accentContainer,
                accentOnContainer = accentOnContainer,
                onOpenUrl = onOpenUrl,
                onCopyEmail = onCopyEmail,
            )
        }
    }
}

@Composable
private fun StaffMemberCard(
    member: ConsolidatedStaffMember,
    isRtl: Boolean,
    accentColor: Color,
    accentContainer: Color,
    accentOnContainer: Color,
    onOpenUrl: (String) -> Unit,
    onCopyEmail: (String) -> Unit,
) {
    val primaryAlign = if (isRtl) TextAlign.Right else TextAlign.Left
    val primaryRole = member.roles.firstOrNull().orEmpty()
    val hasMixedRoles = member.roles.size > 1
    val isExerciseOnly = !hasMixedRoles && isExerciseRole(primaryRole)
    val badgeBg = if (isExerciseOnly) MaterialTheme.colorScheme.tertiaryContainer else accentContainer
    val badgeFg = if (isExerciseOnly) MaterialTheme.colorScheme.onTertiaryContainer else accentOnContainer

    Surface(
        shape = RoundedCornerShape(13.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Instructor header: name + role pill(s) + single email/copy row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BidiText(
                        text = member.name.ifBlank { primaryRole },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = primaryAlign,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!member.email.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onOpenUrl("mailto:${member.email}") }
                                    .padding(vertical = 3.dp, horizontal = 2.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Email,
                                    contentDescription = "Email instructor",
                                    tint = accentColor,
                                    modifier = Modifier.size(14.dp),
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = member.email,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = accentColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onCopyEmail(member.email) },
                                modifier = Modifier.size(26.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = "Copy email",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }

                if (member.roles.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeBg,
                    ) {
                        BidiText(
                            text = member.roles.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            if (!member.officeHours.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    BidiText(
                        text = member.officeHours,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = primaryAlign,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            // Sessions list with per-session group pill on the side
            val visibleSessions = member.sessions.filter { s ->
                !s.schedule.isNullOrBlank() ||
                    !s.location.isNullOrBlank() ||
                    !s.instructionMode.isNullOrBlank() ||
                    s.groupIds.isNotEmpty()
            }
            if (visibleSessions.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        visibleSessions.forEachIndexed { idx, session ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    val timeLine = buildList {
                                        if (hasMixedRoles && session.roleType.isNotBlank()) add(session.roleType)
                                        session.schedule?.takeIf { it.isNotBlank() }?.let(::add)
                                        session.instructionMode?.takeIf { it.isNotBlank() }?.let(::add)
                                    }.joinToString(" · ")
                                    if (timeLine.isNotBlank()) {
                                        BidiText(
                                            text = timeLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = primaryAlign,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    if (!session.location.isNullOrBlank()) {
                                        BidiText(
                                            text = session.location,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = primaryAlign,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }

                                val groupBadge = SyllabusRules.formatSessionGroupLabel(session.groupIds, isRtl)
                                if (groupBadge.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        border = BorderStroke(
                                            width = 1.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        ),
                                    ) {
                                        BidiText(
                                            text = groupBadge,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun isExerciseRole(roleType: String): Boolean =
    roleType.contains("exercise", ignoreCase = true) ||
        roleType.contains("תרגיל") ||
        roleType.contains("מעבדה") ||
        roleType.contains("lab", ignoreCase = true)

@Composable
private fun EvaluationBlockBody(
    block: SyllabusSectionBlock,
    isRtl: Boolean,
) {
    val primaryAlign = if (isRtl) TextAlign.Right else TextAlign.Left
    val segments = remember(block.evaluationItems) {
        SyllabusRules.computeEvaluationSegments(block.evaluationItems)
    }
    val segmentColorByItemIndex = remember(segments) {
        segments.mapIndexed { colorIdx, seg ->
            seg.itemIndex to EvaluationSegmentPalette[colorIdx % EvaluationSegmentPalette.size]
        }.toMap()
    }

    if (segments.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(999.dp)),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            segments.forEachIndexed { idx, seg ->
                Box(
                    modifier = Modifier
                        .weight(seg.fraction)
                        .fillMaxHeight()
                        .background(EvaluationSegmentPalette[idx % EvaluationSegmentPalette.size]),
                )
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        block.evaluationItems.forEachIndexed { idx, item ->
            if (idx > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            }
            val dotColor = segmentColorByItemIndex[idx] ?: MaterialTheme.colorScheme.outline
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BidiText(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = primaryAlign,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!item.comment.isNullOrBlank()) {
                        BidiText(
                            text = item.comment,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = primaryAlign,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (!item.timing.isNullOrBlank()) {
                        BidiText(
                            text = item.timing,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                            textAlign = primaryAlign,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (item.weightText.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        BidiText(
                            text = item.weightText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutlineBlockBody(
    block: SyllabusSectionBlock,
    isRtl: Boolean,
    accentContainer: Color,
    accentOnContainer: Color,
) {
    val primaryAlign = if (isRtl) TextAlign.Right else TextAlign.Left
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        block.outlineRows.forEachIndexed { idx, row ->
            if (idx > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = accentContainer,
                ) {
                    Text(
                        text = row.indexLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accentOnContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (row.subject.isNotBlank()) {
                        BidiText(
                            text = row.subject,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = primaryAlign,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    val tags = buildList {
                        row.dateText?.let { add(it) }
                        row.lessonFormat?.let { add(it) }
                        row.customValue?.let { v ->
                            val prefix = block.outlineCustomColumnLabel?.takeIf { it.isNotBlank() }
                            add(if (prefix != null) "$prefix: $v" else v)
                        }
                    }
                    if (tags.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            tags.forEach { tag ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                ) {
                                    BidiText(
                                        text = tag,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (row.readings.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            row.readings.forEach { reading ->
                                BidiText(
                                    text = "• $reading",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = primaryAlign,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BibliographyBlockBody(
    items: List<SyllabusBibliographyItem>,
    isRtl: Boolean,
    accentColor: Color,
    onOpenUrl: (String) -> Unit,
) {
    val primaryAlign = if (isRtl) TextAlign.Right else TextAlign.Left
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            if (item.isHeading) {
                BidiText(
                    text = item.text,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    textAlign = primaryAlign,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .width(3.dp)
                            .height(16.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(accentColor.copy(alpha = 0.7f)),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        BidiText(
                            text = item.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = primaryAlign,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (item.links.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                item.links.forEach { url ->
                                    Surface(
                                        onClick = { onOpenUrl(url) },
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Link,
                                                contentDescription = null,
                                                tint = accentColor,
                                                modifier = Modifier.size(13.dp),
                                            )
                                            Text(
                                                text = "Open link",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = accentColor,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NumberedItemRow(
    indexLabel: String,
    text: String,
    textAlign: TextAlign,
    accentContainer: Color,
    accentOnContainer: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = accentContainer,
        ) {
            Text(
                text = indexLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accentOnContainer,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
        BidiText(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = textAlign,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MetaPill(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun SyllabusNotPublishedState(
    lastCheckedMs: Long,
    errorMessage: String?,
    onRefresh: () -> Unit,
    onDismissError: () -> Unit,
    onOpenInMoodle: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!errorMessage.isNullOrBlank()) {
            AppErrorBanner(
                message = errorMessage,
                onRetry = onRefresh,
                onDismiss = onDismissError,
                modifier = Modifier.padding(bottom = 20.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(modifier = Modifier.padding(14.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Text(
                text = "No syllabus published",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            val detail = buildString {
                append("This course doesn't have a BGU syllabus linked on Moodle yet.")
                if (lastCheckedMs > 0L) {
                    append("\nLast checked ${formatLastUpdated(lastCheckedMs)}.")
                }
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Button(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Refresh")
                }
                OutlinedButton(onClick = onOpenInMoodle) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open in Moodle")
                }
            }
        }
    }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
