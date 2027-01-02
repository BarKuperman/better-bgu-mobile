package com.betterbgu.app.feature.bgu4u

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
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.bgu4u.Bgu4uRules
import com.betterbgu.app.core.bgu4u.BguCampus
import com.betterbgu.app.core.bgu4u.BguCatalogSearchHit
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets

/**
 * Full-screen Historical Grade Distribution Search screen opened from the `More` hub.
 *
 * Strictly campus-isolated: searches only the active campus (auto-detected from BGU4U or
 * configured in Settings -> Account & Security -> BGU Campus), never mixing Beer-Sheva and Eilat.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoricalDistributionSearchScreen(
    bgu4uViewModel: Bgu4uViewModel,
    onNavigateBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val bgu4uState by bgu4uViewModel.uiState.collectAsStateWithLifecycle()
    val state = bgu4uState.historicalSearch
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val isBrowsingIdle = state.query.isBlank() && state.selectedDepartmentCode == null

    LaunchedEffect(Unit) {
        bgu4uViewModel.openHistoricalSearch()
    }

    AppSnackbarEffect(
        event = bgu4uState.snackbarEvent,
        onConsumed = bgu4uViewModel::consumeSnackbar,
        hostState = snackbarHostState,
    )

    val campusLabelEn = when (state.campus) {
        BguCampus.EILAT -> "Eilat"
        BguCampus.BEER_SHEVA -> "Beer-Sheva"
    }

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Historical Distributions",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val metaLine = if (state.catalogCourseCount > 0 && state.catalogYearRange != null) {
                            "$campusLabelEn · %,d courses (${state.catalogYearRange})".format(state.catalogCourseCount)
                        } else {
                            campusLabelEn
                        }
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Search Bar + Department Quick-Filter Pills
                Column(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth(),
                ) {
                    if (!bgu4uState.isInitialLoading && !bgu4uState.hasId) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Badge,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = "לצפייה בהתפלגויות מ-BGU4U נדרש חיבור תעודת זהות בהגדרות.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onOpenSettings) {
                                    Text("הגדרות")
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    OutlinedTextField(
                        value = state.query,
                        onValueChange = bgu4uViewModel::updateHistoricalQuery,
                        placeholder = {
                            Text(
                                text = "שם קורס, שם ישן או מספר (202.1.1031)...",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                            )
                        },
                        trailingIcon = {
                            if (state.query.isNotEmpty()) {
                                IconButton(onClick = { bgu4uViewModel.updateHistoricalQuery("") }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Clear,
                                        contentDescription = "נקה חיפוש",
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Search,
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                val direct = state.directCodeCandidate
                                if (direct != null && state.searchResults.isEmpty()) {
                                    bgu4uViewModel.openHistoricalDirectCode(direct)
                                } else {
                                    state.searchResults.firstOrNull()?.let(bgu4uViewModel::openHistoricalCatalogCourse)
                                }
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    )

                    if (state.topDepartments.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DepartmentFilterPill(
                                label = "הכל",
                                selected = state.selectedDepartmentCode == null,
                                onClick = { bgu4uViewModel.selectHistoricalDepartment(null) },
                            )
                            state.topDepartments.forEach { dept ->
                                DepartmentFilterPill(
                                    label = "${dept.nameHe} · ${dept.code}",
                                    selected = state.selectedDepartmentCode == dept.code,
                                    onClick = { bgu4uViewModel.selectHistoricalDepartment(dept.code) },
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                }

                // Results List
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    when {
                        state.isLoadingCatalog -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CircularProgressIndicator(strokeWidth = 3.dp)
                                    Text(
                                        text = "טוען קטלוג קורסים (${state.campus.labelHe})...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        state.catalogError != null -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = state.catalogError,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }

                        else -> {
                            LazyColumn(
                                modifier = Modifier
                                    .widthIn(max = 680.dp)
                                    .fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 12.dp,
                                    bottom = 32.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (isBrowsingIdle) {
                                    if (state.recentCourses.isNotEmpty()) {
                                        item(key = "hdr_recents") {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "חיפושים אחרונים (${state.campus.labelHe})",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                TextButton(onClick = bgu4uViewModel::clearHistoricalRecents) {
                                                    Text("נקה")
                                                }
                                            }
                                        }
                                        items(
                                            items = state.recentCourses,
                                            key = { "recent_${it.course.courseCode}" },
                                        ) { hit ->
                                            CatalogCourseRow(
                                                hit = hit,
                                                onClick = {
                                                    focusManager.clearFocus()
                                                    bgu4uViewModel.openHistoricalCatalogCourse(hit)
                                                },
                                            )
                                        }
                                    }

                                    if (state.enrolledCoursesOnCampus.isNotEmpty()) {
                                        item(key = "hdr_enrolled") {
                                            Text(
                                                text = "הקורסים שלך (בדיקת שנים קודמות)",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                                            )
                                        }
                                        items(
                                            items = state.enrolledCoursesOnCampus,
                                            key = { "enrolled_${it.entity.id}" },
                                        ) { course ->
                                            EnrolledQuickRow(
                                                course = course,
                                                onClick = {
                                                    focusManager.clearFocus()
                                                    bgu4uViewModel.openHistoricalEnrolledCourse(course)
                                                },
                                            )
                                        }
                                    }

                                    if (state.searchResults.isNotEmpty()) {
                                        item(key = "hdr_browse") {
                                            Text(
                                                text = "קטלוג ${state.campus.labelHe}",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                                            )
                                        }
                                        items(
                                            items = state.searchResults,
                                            key = { "browse_${it.course.courseCode}" },
                                        ) { hit ->
                                            CatalogCourseRow(
                                                hit = hit,
                                                onClick = {
                                                    focusManager.clearFocus()
                                                    bgu4uViewModel.openHistoricalCatalogCourse(hit)
                                                },
                                            )
                                        }
                                    }
                                } else {
                                    state.directCodeCandidate?.let { directCode ->
                                        item(key = "direct_$directCode") {
                                            DirectCodeLookupRow(
                                                courseCode = directCode,
                                                campus = state.campus,
                                                onClick = {
                                                    focusManager.clearFocus()
                                                    bgu4uViewModel.openHistoricalDirectCode(directCode)
                                                },
                                            )
                                        }
                                    }

                                    if (state.searchResults.isNotEmpty()) {
                                        item(key = "hdr_results") {
                                            Text(
                                                text = "${state.searchResults.size} תוצאות (${state.campus.labelHe})",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        items(
                                            items = state.searchResults,
                                            key = { "res_${it.course.courseCode}" },
                                        ) { hit ->
                                            CatalogCourseRow(
                                                hit = hit,
                                                onClick = {
                                                    focusManager.clearFocus()
                                                    bgu4uViewModel.openHistoricalCatalogCourse(hit)
                                                },
                                            )
                                        }
                                    } else if (state.directCodeCandidate == null) {
                                        item(key = "empty_results") {
                                            Surface(
                                                shape = StudyCardShape,
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                border = BorderStroke(
                                                    1.dp,
                                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                                ),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 8.dp),
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(24.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Text(
                                                        text = "לא נמצאו קורסים תואמים ב${state.campus.labelHe}",
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        textAlign = TextAlign.Center,
                                                    )
                                                    Text(
                                                        text = "נסו שם אחר, שנו קמפוס בהגדרות, או הקלידו מספר קורס מלא בתבנית 202.1.1031 (או 8 ספרות) לשאילתה ישירה.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        textAlign = TextAlign.Center,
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
    }

    bgu4uState.distributionSheet?.let { distSheet ->
        GradeDistributionSheet(
            state = distSheet,
            onDismiss = bgu4uViewModel::dismissDistribution,
            onSelectCohort = bgu4uViewModel::selectDistributionCohort,
            onSelectGradeType = bgu4uViewModel::selectDistributionGradeType,
            onSelectTerm = bgu4uViewModel::selectDistributionTerm,
            onStepTerm = bgu4uViewModel::stepDistributionTerm,
            onToggleMultiYearComparison = bgu4uViewModel::toggleMultiYearComparison,
            onSelectMultiYearCohort = bgu4uViewModel::selectMultiYearCohort,
            onSelectMultiYearSeason = bgu4uViewModel::selectMultiYearSeason,
            onSelectMultiYearMetric = bgu4uViewModel::selectMultiYearMetric,
            onLoadMoreMultiYearTerms = bgu4uViewModel::loadMoreMultiYearTerms,
            onRefresh = bgu4uViewModel::refreshDistribution,
            onRetry = bgu4uViewModel::retryDistribution,
            onOpenOfficialPdf = { bgu4uViewModel.openRegistrarDistributionPdf(context) },
            onShareImage = { bgu4uViewModel.shareDistributionImage(context) },
            onShareOfficialPdf = { bgu4uViewModel.shareRegistrarDistributionPdf(context) },
            onOpenGezerExam = { _, _ -> bgu4uViewModel.dismissDistribution() },
        )
    }
}

@Composable
private fun DepartmentFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(role = Role.Tab, onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun CatalogCourseRow(
    hit: BguCatalogSearchHit,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BidiText(
                    text = hit.course.nameHe,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!hit.matchedAlias.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                    ) {
                        BidiText(
                            text = "לשעבר: ${hit.matchedAlias}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = hit.course.courseCode,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                    val yearFormat = com.betterbgu.app.ui.theme.LocalAcademicYearFormat.current
                    val meta = buildList {
                        hit.matchedPreviousCode?.takeIf { it != hit.course.courseCode }?.let { prev ->
                            add("קוד קודם $prev")
                        }
                        hit.departmentNameHe?.takeIf { it.isNotBlank() }?.let { add(it) }
                        val yearRange = com.betterbgu.app.core.bgu4u.BguCourseCatalogRules
                            .formatActiveYearRangeHe(hit.course.terms, yearFormat)
                            ?: hit.activeYearRangeHe
                        yearRange?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }.joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(
                            text = "· $meta",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun EnrolledQuickRow(
    course: Bgu4uCourseCardModel,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BidiText(
                        text = course.displayTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        val badge = course.entity.numericGrade?.let { "שלך · $it" } ?: "שלך"
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = course.entity.courseCode,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    val yearFormat = com.betterbgu.app.ui.theme.LocalAcademicYearFormat.current
                    Text(
                        text = "· ${Bgu4uRules.formatSemesterLabelHe(course.entity.year, course.entity.semester, yearFormat)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectCodeLookupRow(
    courseCode: String,
    campus: BguCampus,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "חיפוש ישיר לפי מספר קורס",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = courseCode,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Text(
                    text = "לא נמצא בקטלוג המקומי · שאילתה ישירה ל-BGU4U (${campus.labelHe})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
