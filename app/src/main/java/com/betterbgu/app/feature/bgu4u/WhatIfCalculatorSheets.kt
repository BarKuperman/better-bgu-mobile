package com.betterbgu.app.feature.bgu4u

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.bgu4u.Bgu4uRules
import com.betterbgu.app.core.bgu4u.Bgu4uSemesterKey
import com.betterbgu.app.core.bgu4u.BguCampus
import com.betterbgu.app.core.bgu4u.BguCatalogSearchHit
import com.betterbgu.app.core.bgu4u.WhatIfCalculatorRules
import com.betterbgu.app.core.bgu4u.WhatIfCourseItem
import com.betterbgu.app.core.bgu4u.WhatIfCourseSource
import com.betterbgu.app.core.bgu4u.WhatIfGradeComponent
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private val BreakdownSegmentColors = listOf(
    Color(0xFFF47B20),
    Color(0xFF0E6774),
    Color(0xFF2563EB),
    Color(0xFF7C3AED),
    Color(0xFF0D9488),
    Color(0xFFE11D48),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WhatIfCourseEditorContent(
    course: WhatIfCourseItem,
    suggestedSemesters: List<Bgu4uSemesterKey>,
    onUpdateCredits: (Double) -> Unit,
    onUpdateDirectGrade: (Int?) -> Unit,
    onUpdateIncluded: (Boolean) -> Unit,
    onSetUseBreakdown: (Boolean) -> Unit,
    onUpdateComponents: (List<WhatIfGradeComponent>) -> Unit,
    onUpdateCustomMeta: (title: String?, year: Int?, semester: Int?) -> Unit,
    onRevertBgu4u: () -> Unit,
    onDeleteCustom: () -> Unit,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var creditsText by remember(course.id) {
        mutableStateOf(formatWhatIfCredits(course.credits))
    }
    var creditsFocused by remember(course.id) { mutableStateOf(false) }
    LaunchedEffect(course.id, course.credits, creditsFocused) {
        if (!creditsFocused) {
            creditsText = formatWhatIfCredits(course.credits)
        }
    }

    var directGradeText by remember(course.id) {
        mutableStateOf(course.directGrade?.toString().orEmpty())
    }
    var directGradeFocused by remember(course.id) { mutableStateOf(false) }
    LaunchedEffect(course.id, course.directGrade, directGradeFocused) {
        if (!directGradeFocused) {
            directGradeText = course.directGrade?.toString().orEmpty()
        }
    }

    var customTitleText by remember(course.id) {
        mutableStateOf(course.title)
    }
    var showCustomTermPicker by remember(course.id) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { focusManager.clearFocus() })
                }
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header Card: Course Identity + Revert/Delete + Include Toggle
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
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            BidiText(
                                text = course.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val yearFormat = com.betterbgu.app.ui.theme.LocalAcademicYearFormat.current
                            val subline = buildString {
                                if (course.courseCode.isNotBlank()) {
                                    append(course.courseCode)
                                    append(" · ")
                                }
                                append(course.semesterKey.displayLabel(yearFormat))
                            }
                            BidiText(
                                text = subline,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (course.source == WhatIfCourseSource.BGU4U && course.isModified) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(role = Role.Button, onClick = onRevertBgu4u),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.RestartAlt,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = "אפס",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            } else if (course.source != WhatIfCourseSource.BGU4U) {
                                IconButton(onClick = onDeleteCustom) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "מחק קורס",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }

                            if (onClose != null) {
                                IconButton(onClick = onClose) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "סגור",
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Switch(
                                checked = course.isIncluded,
                                onCheckedChange = onUpdateIncluded,
                            )
                            Text(
                                text = "כלול בחישוב הממוצע",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        WhatIfGradeBadge(
                            grade = course.effectiveGrade,
                            originalGrade = if (course.isGradeModified) course.originalGrade else null,
                            status = course.originalStatus,
                        )
                    }

                    if (course.isSupersededRetake) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "קיים ניסיון חדש יותר עם ציון לאותו קורס — מוחלף אוטומטית בחישוב הממוצע.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            // Custom course title & semester editing
            if (course.source != WhatIfCourseSource.BGU4U) {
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
                        if (course.source == WhatIfCourseSource.FREE) {
                            OutlinedTextField(
                                value = customTitleText,
                                onValueChange = { next ->
                                    customTitleText = next
                                    if (next.isNotBlank()) {
                                        onUpdateCustomMeta(next, null, null)
                                    }
                                },
                                label = { Text("שם הקורס") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Text(
                            text = "סמסטר",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        WhatIfSemesterPickerRow(
                            selectedTerm = course.semesterKey,
                            suggestedTerms = suggestedSemesters,
                            showCustomPicker = showCustomTermPicker,
                            onToggleCustomPicker = { showCustomTermPicker = !showCustomTermPicker },
                            onSelectPresetTerm = { term ->
                                showCustomTermPicker = false
                                onUpdateCustomMeta(null, term.year, term.semester)
                            },
                            onUpdateCustomTerm = { term ->
                                onUpdateCustomMeta(null, term.year, term.semester)
                            },
                        )
                    }
                }
            }

            // Credits (נק"ז) Card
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "נקודות זכות (נק\"ז)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            course.originalCredits?.let { orig ->
                                Text(
                                    text = "רשמי: ${formatWhatIfCredits(orig)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                StepperIconButton(
                                    icon = Icons.Outlined.Remove,
                                    contentDescription = "Decrease credits",
                                    onClick = {
                                        focusManager.clearFocus()
                                        val next = ((course.credits - 0.5).coerceAtLeast(0.0) * 10).roundToInt() / 10.0
                                        creditsText = formatWhatIfCredits(next)
                                        onUpdateCredits(next)
                                    },
                                )
                                WhatIfCenteredNumberBox(
                                    value = creditsText,
                                    onValueChange = { raw ->
                                        val filtered = raw.filter { it.isDigit() || it == '.' }.take(5)
                                        creditsText = filtered
                                        filtered.toDoubleOrNull()?.let { parsed ->
                                            if (parsed in 0.0..30.0) onUpdateCredits(parsed)
                                        }
                                    },
                                    keyboardType = KeyboardType.Decimal,
                                    onFocusChange = { creditsFocused = it },
                                )
                                StepperIconButton(
                                    icon = Icons.Outlined.Add,
                                    contentDescription = "Increase credits",
                                    onClick = {
                                        focusManager.clearFocus()
                                        val next = ((course.credits + 0.5).coerceAtMost(30.0) * 10).roundToInt() / 10.0
                                        creditsText = formatWhatIfCredits(next)
                                        onUpdateCredits(next)
                                    },
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        WhatIfCalculatorRules.CREDIT_PRESETS.forEach { preset ->
                            val selected = abs(course.credits - preset) <= 0.01
                            WhatIfChoiceChip(
                                label = formatWhatIfCredits(preset),
                                selected = selected,
                                onClick = {
                                    focusManager.clearFocus()
                                    creditsText = formatWhatIfCredits(preset)
                                    onUpdateCredits(preset)
                                },
                            )
                        }
                    }
                }
            }

            // Grade Mode Card: Direct Grade OR Weighted Percentage Breakdown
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
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "חישוב ציון בקורס",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WhatIfChoiceChip(
                                label = "ציון ישיר",
                                selected = !course.useBreakdown,
                                onClick = { onSetUseBreakdown(false) },
                            )
                            WhatIfChoiceChip(
                                label = "חלוקה באחוזים",
                                selected = course.useBreakdown,
                                onClick = { onSetUseBreakdown(true) },
                            )
                        }
                    }

                    if (!course.useBreakdown) {
                        // Direct grade controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text(
                                    text = "ציון משוער (0–100)",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                if (course.directGrade != null) {
                                    TextButton(
                                        onClick = {
                                            directGradeText = ""
                                            onUpdateDirectGrade(null)
                                        },
                                        contentPadding = PaddingValues(0.dp),
                                    ) {
                                        Text(
                                            text = "נקה ציון (ללא ציון)",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    StepperIconButton(
                                        icon = Icons.Outlined.Remove,
                                        contentDescription = "Decrease grade",
                                        onClick = {
                                            focusManager.clearFocus()
                                            val next = ((course.directGrade ?: 80) - 1).coerceIn(0, 100)
                                            directGradeText = next.toString()
                                            onUpdateDirectGrade(next)
                                        },
                                    )
                                    WhatIfCenteredNumberBox(
                                        value = directGradeText,
                                        onValueChange = { raw ->
                                            val filtered = raw.filter { it.isDigit() }.take(3)
                                            directGradeText = filtered
                                            if (filtered.isEmpty()) {
                                                onUpdateDirectGrade(null)
                                            } else {
                                                filtered.toIntOrNull()?.let { parsed ->
                                                    onUpdateDirectGrade(parsed.coerceIn(0, 100))
                                                }
                                            }
                                        },
                                        placeholder = "—",
                                        keyboardType = KeyboardType.Number,
                                        onFocusChange = { directGradeFocused = it },
                                    )
                                    StepperIconButton(
                                        icon = Icons.Outlined.Add,
                                        contentDescription = "Increase grade",
                                        onClick = {
                                            focusManager.clearFocus()
                                            val next = ((course.directGrade ?: 80) + 1).coerceIn(0, 100)
                                            directGradeText = next.toString()
                                            onUpdateDirectGrade(next)
                                        },
                                    )
                                }
                            }
                        }

                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Slider(
                                value = (course.directGrade ?: 85).toFloat(),
                                onValueChange = { value ->
                                    focusManager.clearFocus()
                                    val rounded = value.roundToInt().coerceIn(0, 100)
                                    directGradeText = rounded.toString()
                                    onUpdateDirectGrade(rounded)
                                },
                                valueRange = 50f..100f,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            WhatIfCalculatorRules.GRADE_PRESETS.forEach { preset ->
                                WhatIfChoiceChip(
                                    label = preset.toString(),
                                    selected = course.directGrade == preset,
                                    onClick = {
                                        focusManager.clearFocus()
                                        directGradeText = preset.toString()
                                        onUpdateDirectGrade(preset)
                                    },
                                )
                            }
                        }
                    } else {
                        // Weighted Percentage Breakdown
                        WhatIfBreakdownEditorSection(
                            components = course.components,
                            breakdownResult = course.breakdownResult
                                ?: WhatIfCalculatorRules.computeBreakdown(course.components),
                            onUpdateComponents = onUpdateComponents,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhatIfBreakdownEditorSection(
    components: List<WhatIfGradeComponent>,
    breakdownResult: com.betterbgu.app.core.bgu4u.WhatIfBreakdownResult,
    onUpdateComponents: (List<WhatIfGradeComponent>) -> Unit,
) {
    val totalWeightInt = breakdownResult.totalWeight.roundToInt()
    val weightValid = abs(breakdownResult.totalWeight - 100.0) < 0.01

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Weight summary & segmented bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "סך משקלים: $totalWeightInt%",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (weightValid) {
                    rememberBgu4uGradeTone(95.0).content
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
            Text(
                text = if (breakdownResult.exactGrade != null) {
                    "ציון משוקלל: ${String.format(Locale.US, "%.1f", breakdownResult.exactGrade)}"
                } else {
                    "ציון משוקלל: —"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        // Visual weight progress bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val denom = maxOf(breakdownResult.totalWeight, 100.0).coerceAtLeast(1.0)
                components.forEachIndexed { idx, comp ->
                    if (comp.weightPercent > 0.0) {
                        val fraction = (comp.weightPercent / denom).toFloat().coerceIn(0.01f, 1f)
                        Box(
                            modifier = Modifier
                                .weight(fraction)
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(BreakdownSegmentColors[idx % BreakdownSegmentColors.size]),
                        )
                    }
                }
                if (breakdownResult.totalWeight < 100.0) {
                    val remaining = ((100.0 - breakdownResult.totalWeight) / 100.0).toFloat()
                    if (remaining > 0.005f) {
                        Spacer(modifier = Modifier.weight(remaining))
                    }
                }
            }
        }

        // Component rows
        components.forEachIndexed { idx, comp ->
            key(comp.id) {
                WhatIfComponentRow(
                    component = comp,
                    accentDot = BreakdownSegmentColors[idx % BreakdownSegmentColors.size],
                    onChange = { updated ->
                        val next = components.toMutableList()
                        val targetIdx = next.indexOfFirst { it.id == comp.id }
                        if (targetIdx >= 0) {
                            next[targetIdx] = updated
                            onUpdateComponents(next)
                        }
                    },
                    onDelete = {
                        val next = components.filterNot { it.id == comp.id }
                        onUpdateComponents(next)
                    },
                )
            }
        }

        // Quick-add component presets
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WhatIfCalculatorRules.COMPONENT_PRESETS.forEach { preset ->
                val remaining = (100.0 - breakdownResult.totalWeight).coerceAtLeast(0.0)
                val suggestedWeight = if (remaining in 1.0..preset.defaultWeight) remaining else preset.defaultWeight
                WhatIfChoiceChip(
                    label = "+ ${preset.name}",
                    selected = false,
                    onClick = {
                        onUpdateComponents(
                            components + WhatIfGradeComponent(
                                id = "comp_${UUID.randomUUID()}",
                                name = preset.name,
                                weightPercent = suggestedWeight,
                                score = null,
                                isShield = preset.defaultShield,
                            ),
                        )
                    },
                )
            }
        }

        // Contextual Insight / Warning Banner
        val insightBg: Color
        val insightFg: Color
        val insightText: String
        when {
            !weightValid -> {
                val warnTone = rememberBgu4uGradeTone(80.0)
                insightBg = warnTone.container
                insightFg = warnTone.content
                insightText = "סך האחוזים הוא $totalWeightInt% (מומלץ להגיע ל-100%). החישוב מנורמל לפי המשקלים הקיימים."
            }
            breakdownResult.missingComponentName != null && breakdownResult.requiredForTarget90 != null -> {
                insightBg = MaterialTheme.colorScheme.tertiaryContainer
                insightFg = MaterialTheme.colorScheme.onTertiaryContainer
                val req90 = breakdownResult.requiredForTarget90
                val req56 = breakdownResult.requiredForPass56
                insightText = buildString {
                    if (req90 <= 100) {
                        append("כדי לקבל 90 בקורס, נדרש $req90 ב${breakdownResult.missingComponentName}.")
                    } else {
                        append("לא ניתן להגיע ל-90 עם הציונים הקיימים.")
                    }
                    if (req56 != null && req56 in 1..100) {
                        append(" לעובר (56): נדרש $req56.")
                    }
                }
            }
            breakdownResult.hasBlankComponent -> {
                insightBg = MaterialTheme.colorScheme.surfaceContainer
                insightFg = MaterialTheme.colorScheme.onSurfaceVariant
                insightText = "הזן ציונים לכל הרכיבים כדי לעדכן את ממוצע התואר, או השאר רכיב אחד ריק כדי לחשב ציון נדרש."
            }
            else -> {
                insightBg = MaterialTheme.colorScheme.tertiaryContainer
                insightFg = MaterialTheme.colorScheme.onTertiaryContainer
                insightText = "טיפ: סמן \"מגן\" לרכיב שנחשב רק אם הוא מעלה את הציון מעל הבחינה."
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = insightBg,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = insightText,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = insightFg,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            )
        }
    }
}

@Composable
private fun WhatIfComponentRow(
    component: WhatIfGradeComponent,
    accentDot: Color,
    onChange: (WhatIfGradeComponent) -> Unit,
    onDelete: () -> Unit,
) {
    var nameText by remember(component.id) { mutableStateOf(component.name) }
    var weightText by remember(component.id) {
        mutableStateOf(formatWhatIfCredits(component.weightPercent))
    }
    var scoreText by remember(component.id) {
        mutableStateOf(component.score?.let { formatWhatIfCredits(it) }.orEmpty())
    }

    fun emitUpdated(
        nextName: String = nameText,
        nextWeight: String = weightText,
        nextScore: String = scoreText,
        nextShield: Boolean = component.isShield,
    ) {
        val parsedWeight = nextWeight.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0
        val parsedScore = if (nextScore.isEmpty()) {
            null
        } else {
            nextScore.toDoubleOrNull()?.coerceIn(0.0, 100.0)
        }
        onChange(
            component.copy(
                name = nextName,
                weightPercent = parsedWeight,
                score = parsedScore,
                isShield = nextShield,
            ),
        )
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(accentDot),
                )
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { next ->
                        nameText = next
                        emitUpdated(nextName = next)
                    },
                    placeholder = { Text("שם רכיב") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (component.isShield) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Checkbox) {
                            emitUpdated(nextShield = !component.isShield)
                        },
                ) {
                    Text(
                        text = "מגן",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (component.isShield) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "הסר רכיב",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == '.' }.take(5)
                            weightText = filtered
                            emitUpdated(nextWeight = filtered)
                        },
                        label = { Text("משקל %") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = scoreText,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == '.' }.take(5)
                            scoreText = filtered
                            emitUpdated(nextScore = filtered)
                        },
                        label = { Text("ציון (אופציונלי)") },
                        placeholder = { Text("?") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun WhatIfAddCourseSheetContent(
    catalogState: WhatIfCatalogPickerState,
    suggestedSemesters: List<Bgu4uSemesterKey>,
    onUpdateQuery: (String) -> Unit,
    onConfirmAdd: (
        source: WhatIfCourseSource,
        courseCode: String,
        title: String,
        year: Int,
        semester: Int,
        credits: Double,
        initialGrade: Int?,
        openBreakdownAfterAdd: Boolean,
    ) -> Unit,
    onDismiss: () -> Unit,
    isFullScreenHost: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var addMode by rememberSaveable { mutableStateOf(WhatIfCourseSource.CATALOG) }
    var pickedCatalogCode by rememberSaveable { mutableStateOf<String?>(null) }
    var pickedCatalogName by rememberSaveable { mutableStateOf<String?>(null) }
    var freeTitle by rememberSaveable { mutableStateOf("") }
    var credits by rememberSaveable { mutableDoubleStateOf(4.0) }
    var creditsText by rememberSaveable { mutableStateOf("4") }
    var gradeText by rememberSaveable { mutableStateOf("90") }

    val defaultTerm = suggestedSemesters.firstOrNull() ?: Bgu4uSemesterKey(year = 2027, semester = 1)
    var selectedYear by rememberSaveable { mutableIntStateOf(defaultTerm.year) }
    var selectedSemesterNum by rememberSaveable { mutableIntStateOf(defaultTerm.semester) }
    var showCustomTermPicker by rememberSaveable { mutableStateOf(false) }

    val selectedTerm = Bgu4uSemesterKey(selectedYear, selectedSemesterNum)
    val addFocusManager = LocalFocusManager.current

    val campusLabelHe = when (catalogState.campus) {
        BguCampus.EILAT -> "אילת"
        BguCampus.BEER_SHEVA -> "באר שבע"
    }

    val canSubmit = when (addMode) {
        WhatIfCourseSource.CATALOG -> !pickedCatalogCode.isNullOrBlank() && !pickedCatalogName.isNullOrBlank()
        WhatIfCourseSource.FREE -> freeTitle.trim().isNotEmpty()
        WhatIfCourseSource.BGU4U -> false
    }

    val submitCourse: (Boolean) -> Unit = { openBreakdown ->
        val parsedGrade = gradeText.toIntOrNull()?.coerceIn(0, 100)
        val resolvedCode = if (addMode == WhatIfCourseSource.CATALOG) pickedCatalogCode.orEmpty() else ""
        val resolvedTitle = if (addMode == WhatIfCourseSource.CATALOG) {
            pickedCatalogName.orEmpty()
        } else {
            freeTitle.trim()
        }
        onConfirmAdd(
            addMode,
            resolvedCode,
            resolvedTitle,
            selectedYear,
            selectedSemesterNum,
            credits,
            parsedGrade,
            openBreakdown,
        )
    }

    val headerBar: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isFullScreenHost) {
                        Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets)
                    } else {
                        Modifier
                    },
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "הוסף קורס למחשבון",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Outlined.Close, contentDescription = "סגור")
                }
            }
            HorizontalDivider(
                thickness = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
        }
    }

    val bottomActionBar: @Composable () -> Unit = {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isFullScreenHost) {
                            Modifier.windowInsetsPadding(
                                WindowInsets.navigationBars
                                    .union(WindowInsets.tappableElement)
                                    .union(WindowInsets.ime),
                            )
                        } else {
                            Modifier.imePadding()
                        },
                    ),
            ) {
                HorizontalDivider(
                    thickness = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = { submitCourse(false) },
                        enabled = canSubmit,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Text(
                            text = "הוסף למחשבון",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    FilledTonalButton(
                        onClick = { submitCourse(true) },
                        enabled = canSubmit,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Text(
                            text = "הוסף + פירוט %",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    val scrollBody: @Composable (Modifier) -> Unit = { bodyModifier ->
        // Single smooth LazyColumn (no nested LazyColumn inside verticalScroll)
        LazyColumn(
            modifier = bodyModifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { addFocusManager.clearFocus() })
                },
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
                // Color-only mode tabs (Catalog vs Free)
                item(key = "add_mode_tabs") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            listOf(
                                WhatIfCourseSource.CATALOG to "מקטלוג BGU",
                                WhatIfCourseSource.FREE to "קורס חופשי",
                            ).forEach { (mode, label) ->
                                val active = addMode == mode
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        Color.Transparent
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(role = Role.Tab) { addMode = mode },
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(vertical = 9.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            color = if (active) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Free course name goes first when in Free mode
                if (addMode == WhatIfCourseSource.FREE) {
                    item(key = "add_free_name_card") {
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
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = freeTitle,
                                    onValueChange = { freeTitle = it },
                                    label = { Text("שם הקורס") },
                                    placeholder = { Text("לדוגמה: סמינר בינה מלאכותית") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                // Semester Picker Card (Gregorian year + semester stored cleanly)
                item(key = "add_semester_card") {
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
                            Text(
                                text = "באיזה סמסטר הקורס יילקח?",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            WhatIfSemesterPickerRow(
                                selectedTerm = selectedTerm,
                                suggestedTerms = suggestedSemesters,
                                showCustomPicker = showCustomTermPicker,
                                onToggleCustomPicker = { showCustomTermPicker = !showCustomTermPicker },
                                onSelectPresetTerm = { term ->
                                    selectedYear = term.year
                                    selectedSemesterNum = term.semester
                                    showCustomTermPicker = false
                                },
                                onUpdateCustomTerm = { term ->
                                    selectedYear = term.year
                                    selectedSemesterNum = term.semester
                                },
                            )
                        }
                    }
                }

                // Credits & Initial Grade Card
                item(key = "add_credits_grade_card") {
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
                            Text(
                                text = "נק\"ז וציון התחלתי",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                WhatIfCalculatorRules.CREDIT_PRESETS.forEach { preset ->
                                    WhatIfChoiceChip(
                                        label = formatWhatIfCredits(preset),
                                        selected = abs(credits - preset) <= 0.01,
                                        onClick = {
                                            addFocusManager.clearFocus()
                                            credits = preset
                                            creditsText = formatWhatIfCredits(preset)
                                        },
                                    )
                                }
                            }

                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedTextField(
                                        value = creditsText,
                                        onValueChange = { raw ->
                                            val filtered = raw.filter { it.isDigit() || it == '.' }
                                            creditsText = filtered
                                            filtered.toDoubleOrNull()?.let { parsed ->
                                                if (parsed in 0.0..30.0) credits = parsed
                                            }
                                        },
                                        label = {
                                            Text(
                                                text = "נק\"ז",
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = gradeText,
                                        onValueChange = { raw ->
                                            gradeText = raw.filter { it.isDigit() }.take(3)
                                        },
                                        label = {
                                            Text(
                                                text = "ציון משוער",
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        placeholder = { Text("ללא") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                // Catalog Search + Results (flat items inside single LazyColumn)
                if (addMode == WhatIfCourseSource.CATALOG) {
                    item(key = "add_catalog_search_header") {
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
                                if (!pickedCatalogName.isNullOrBlank() && !pickedCatalogCode.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            BidiText(
                                                text = "נבחר: $pickedCatalogName ($pickedCatalogCode)",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(
                                                onClick = {
                                                    pickedCatalogCode = null
                                                    pickedCatalogName = null
                                                },
                                                modifier = Modifier.size(24.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Clear,
                                                    contentDescription = "נקה בחירה",
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = catalogState.query,
                                    onValueChange = onUpdateQuery,
                                    placeholder = {
                                        Text(
                                            text = "חפש לפי שם קורס או מספר...",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(imageVector = Icons.Outlined.Search, contentDescription = null)
                                    },
                                    trailingIcon = {
                                        if (catalogState.query.isNotEmpty()) {
                                            IconButton(onClick = { onUpdateQuery("") }) {
                                                Icon(imageVector = Icons.Outlined.Clear, contentDescription = "נקה")
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    keyboardOptions = KeyboardOptions(
                                        autoCorrectEnabled = false,
                                        imeAction = ImeAction.Search,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val metaText = if (catalogState.catalogCourseCount > 0) {
                                        "$campusLabelHe · %,d קורסים".format(catalogState.catalogCourseCount)
                                    } else {
                                        campusLabelHe
                                    }
                                    Text(
                                        text = metaText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    catalogState.catalogYearRange?.let { range ->
                                        Text(
                                            text = range,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (catalogState.isLoading) {
                        item(key = "add_catalog_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(100.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(26.dp),
                                    strokeWidth = 2.5.dp,
                                )
                            }
                        }
                    } else if (catalogState.errorMessage != null) {
                        item(key = "add_catalog_error") {
                            Text(
                                text = catalogState.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    } else {
                        items(
                            items = catalogState.results.take(40),
                            key = { "cat_${it.course.courseCode}" },
                        ) { hit ->
                            val isPicked = pickedCatalogCode == hit.course.courseCode
                            WhatIfCatalogHitRow(
                                hit = hit,
                                selected = isPicked,
                                onClick = {
                                    pickedCatalogCode = hit.course.courseCode
                                    pickedCatalogName = hit.course.nameHe
                                },
                            )
                        }
                    }
                }
            }
        }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        if (isFullScreenHost) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = appScaffoldContentWindowInsets(),
                topBar = headerBar,
                bottomBar = bottomActionBar,
                modifier = modifier.fillMaxSize(),
            ) { innerPadding ->
                ReadableWidthContainer(
                    maxWidth = 680.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding),
                ) {
                    scrollBody(Modifier.fillMaxSize())
                }
            }
        } else {
            Column(modifier = modifier.fillMaxSize()) {
                headerBar()
                scrollBody(Modifier.weight(1f))
                bottomActionBar()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhatIfSemesterPickerRow(
    selectedTerm: Bgu4uSemesterKey,
    suggestedTerms: List<Bgu4uSemesterKey>,
    showCustomPicker: Boolean,
    onToggleCustomPicker: () -> Unit,
    onSelectPresetTerm: (Bgu4uSemesterKey) -> Unit,
    onUpdateCustomTerm: (Bgu4uSemesterKey) -> Unit,
) {
    val yearFormat = com.betterbgu.app.ui.theme.LocalAcademicYearFormat.current
    val isCustomSelected = selectedTerm !in suggestedTerms
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            suggestedTerms.forEach { term ->
                WhatIfChoiceChip(
                    label = term.displayLabel(yearFormat),
                    selected = !showCustomPicker && term == selectedTerm,
                    onClick = { onSelectPresetTerm(term) },
                )
            }
            WhatIfChoiceChip(
                label = if (isCustomSelected) "${selectedTerm.displayLabel(yearFormat)} (אחר)" else "אחר...",
                selected = showCustomPicker || isCustomSelected,
                onClick = onToggleCustomPicker,
            )
        }

        if (showCustomPicker) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "שנה אקדמית",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StepperIconButton(
                                    icon = Icons.Outlined.Remove,
                                    contentDescription = "Previous year",
                                    onClick = {
                                        val nextYear = (selectedTerm.year - 1).coerceIn(2015, 2035)
                                        onUpdateCustomTerm(Bgu4uSemesterKey(nextYear, selectedTerm.semester.coerceIn(1, 3)))
                                    },
                                )
                                val yearLabel = when (yearFormat) {
                                    com.betterbgu.app.core.settings.AcademicYearFormat.GREGORIAN ->
                                        selectedTerm.year.toString()
                                    com.betterbgu.app.core.settings.AcademicYearFormat.HEBREW -> {
                                        val hebYear = Bgu4uRules.formatHebrewAcademicYear(selectedTerm.year)
                                        if (hebYear != null) "$hebYear (${selectedTerm.year})" else selectedTerm.year.toString()
                                    }
                                }
                                Text(
                                    text = yearLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                StepperIconButton(
                                    icon = Icons.Outlined.Add,
                                    contentDescription = "Next year",
                                    onClick = {
                                        val nextYear = (selectedTerm.year + 1).coerceIn(2015, 2035)
                                        onUpdateCustomTerm(Bgu4uSemesterKey(nextYear, selectedTerm.semester.coerceIn(1, 3)))
                                    },
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            1 to "סמסטר א'",
                            2 to "סמסטר ב'",
                            3 to "קיץ",
                        ).forEach { (semNum, label) ->
                            val active = selectedTerm.semester == semNum
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (active) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(role = Role.RadioButton) {
                                        onUpdateCustomTerm(Bgu4uSemesterKey(selectedTerm.year.coerceIn(2015, 2035), semNum))
                                    },
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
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

@Composable
private fun WhatIfCatalogHitRow(
    hit: BguCatalogSearchHit,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.RadioButton, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                BidiText(
                    text = hit.course.nameHe,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    append(hit.course.courseCode)
                    hit.departmentNameHe?.takeIf { it.isNotBlank() }?.let {
                        append(" · ")
                        append(it)
                    }
                }
                BidiText(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            hit.activeYearRangeHe?.let { range ->
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = range,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
internal fun WhatIfChoiceChip(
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
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun WhatIfCenteredNumberBox(
    value: String,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType,
    onFocusChange: (Boolean) -> Unit,
    placeholder: String = "",
) {
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (isFocused) 1.5.dp else 1.dp,
            color = if (isFocused) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = Modifier
            .width(68.dp)
            .height(38.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
        ) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { state ->
                        isFocused = state.isFocused
                        onFocusChange(state.isFocused)
                    },
            )
        }
    }
}

@Composable
private fun StepperIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
