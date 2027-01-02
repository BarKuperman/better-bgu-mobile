package com.betterbgu.app.feature.coursehub

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.feature.announcements.openAnnouncementLink
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.CourseAccentColors
import com.betterbgu.app.ui.theme.CourseIconOption
import com.betterbgu.app.ui.theme.CourseIconRules
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.ResolvedCourseAccent
import com.betterbgu.app.ui.theme.StudyBannerShape
import com.betterbgu.app.ui.theme.StudyCardShape
import com.betterbgu.app.ui.theme.StudyIcon
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import com.betterbgu.app.ui.theme.imageVector
import com.betterbgu.app.ui.theme.rememberCourseAccent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val termDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

private val rainbowColors = listOf(
    Color(0xFFEF4444),
    Color(0xFFF59E0B),
    Color(0xFFEAB308),
    Color(0xFF22C55E),
    Color(0xFF06B6D4),
    Color(0xFF3B82F6),
    Color(0xFF8B5CF6),
    Color(0xFFEC4899),
    Color(0xFFEF4444),
)

private sealed interface ColorGridSlot {
    data class Preset(val hex: String, val label: String) : ColorGridSlot
    data object CustomRainbow : ColorGridSlot
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseDetailsScreen(
    courseId: Long,
    viewModel: CourseDetailsViewModel,
    onNavigateBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showCustomColorDialog by rememberSaveable(courseId) { mutableStateOf(false) }

    AppSnackbarEffect(uiState.snackbarMessage, viewModel::consumeSnackbar, snackbarHostState)

    val course = uiState.course
    val courseName = course?.fullname?.takeIf { it.isNotBlank() }
        ?: if (uiState.isInitialLoading) "" else "Course"
    val moodleCourseUrl = course?.viewUrl?.takeIf { it.isNotBlank() }
        ?: "${MoodleHttpClient.BASE_URL}/course/view.php?id=$courseId"
    val resolvedAccent = requireNotNull(rememberCourseAccent(course?.accentColorHex, course?.id ?: courseId))
    val resolvedIcon = remember(course?.iconKey, courseName) {
        CourseIconRules.resolve(course?.iconKey, courseName)
    }
    val autoIcon = remember(courseName) {
        CourseIconRules.defaultForTitle(courseName)
    }
    val staffList = remember(course?.teachers) {
        CourseIconRules.parseCourseStaff(course?.teachers)
    }
    val savedAccentHex = remember(course?.accentColorHex) {
        CourseAccentColors.normalizeHexOrNull(course?.accentColorHex)
    }
    val activeHex = savedAccentHex ?: CourseAccentColors.defaultHex(courseId)
    val isCustomNonPresetColor = remember(savedAccentHex) {
        CourseAccentColors.isCustomGridColor(savedAccentHex)
    }

    val colorSlots = remember {
        buildList<ColorGridSlot> {
            CourseAccentColors.DETAIL_GRID_PRESETS.forEach { (hex, label) ->
                add(ColorGridSlot.Preset(hex, label))
            }
            add(ColorGridSlot.CustomRainbow)
        }
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        viewModel.showMessage("$label copied")
    }

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Course Details",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { openAnnouncementLink(context, moodleCourseUrl) }) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in Moodle")
                    }
                },
            )
        },
    ) { innerPadding ->
        ReadableWidthContainer(
            maxWidth = 760.dp,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (uiState.isInitialLoading) {
                Box(modifier = Modifier.fillMaxSize())
            } else if (course == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.School,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = "Course not found",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "This course is no longer in your cached list (Moodle ID #$courseId).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // 1. Live appearance preview banner (rendered on frame 0 via cached course snapshot)
                    item(key = "preview") {
                        CourseDetailsPreviewCard(
                            courseName = courseName,
                            courseNumber = course?.shortname.orEmpty(),
                            teachers = course?.teachers.orEmpty(),
                            accent = resolvedAccent,
                            icon = resolvedIcon,
                        )
                    }

                    // 2. Full Course Information
                    item(key = "info") {
                        DetailsSectionCard(title = "Information") {
                            InfoRow(
                                icon = Icons.Outlined.School,
                                label = "Course name",
                                value = courseName,
                                onCopy = if (courseName.isNotBlank()) {
                                    { copyToClipboard("Course name", courseName) }
                                } else {
                                    null
                                },
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                            val shortname = course?.shortname?.trim().orEmpty()
                            InfoRow(
                                icon = Icons.Outlined.Tag,
                                label = "Course number",
                                value = if (shortname.isNotBlank()) shortname else "Not listed",
                                supporting = "Moodle ID #$courseId",
                                onCopy = if (shortname.isNotBlank()) {
                                    { copyToClipboard("Course number", shortname) }
                                } else {
                                    { copyToClipboard("Course ID", courseId.toString()) }
                                },
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                            StaffInfoBlock(staff = staffList)

                            val category = course?.courseCategory?.trim().orEmpty()
                            if (category.isNotBlank()) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                )
                                InfoRow(
                                    icon = Icons.Outlined.Category,
                                    label = "Department / Category",
                                    value = category,
                                )
                            }

                            val termText = remember(course?.startDate, course?.endDate) {
                                formatCourseTerm(course?.startDate ?: 0L, course?.endDate ?: 0L)
                            }
                            if (termText != null) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                )
                                InfoRow(
                                    icon = Icons.Outlined.CalendarToday,
                                    label = "Course dates",
                                    value = termText,
                                )
                            }
                        }
                    }

                    // 3. Logo Options (locked header height — zero shift on selection/reset)
                    item(key = "logo") {
                        val isAuto = course?.iconKey.isNullOrBlank()
                        DetailsSectionCard(
                            title = "Logo",
                            headerTrailing = {
                                SectionStatusOrReset(
                                    isCustomized = !isAuto,
                                    defaultLabel = "Auto (${autoIcon.label})",
                                    resetLabel = "Reset to Auto",
                                    onReset = { viewModel.setIconKey(null) },
                                )
                            },
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CourseIconOption.entries.chunked(4).forEach { rowIcons ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        rowIcons.forEach { option ->
                                            CourseLogoChoiceTile(
                                                option = option,
                                                selected = resolvedIcon == option,
                                                accent = resolvedAccent,
                                                onClick = { viewModel.setIconKey(option.key) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(4 - rowIcons.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Color Options (2x6 grid: 11 presets + 1 rainbow custom swatch)
                    item(key = "color") {
                        val hasCustomColor = savedAccentHex != null
                        DetailsSectionCard(
                            title = "Color",
                            headerTrailing = {
                                SectionStatusOrReset(
                                    isCustomized = hasCustomColor,
                                    defaultLabel = "Default",
                                    resetLabel = "Reset",
                                    onReset = { viewModel.setAccentColor(null) },
                                )
                            },
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                colorSlots.chunked(6).forEach { rowSlots ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        rowSlots.forEach { slot ->
                                            when (slot) {
                                                is ColorGridSlot.Preset -> {
                                                    val swatchArgb = CourseAccentColors.parseArgbOrNull(slot.hex)!!
                                                    val swatchColor = Color(swatchArgb)
                                                    val isSelected = !isCustomNonPresetColor &&
                                                        activeHex.equals(slot.hex, ignoreCase = true)
                                                    val checkTint = if (swatchColor.luminance() > 0.179f) {
                                                        Color(0xFF151719)
                                                    } else {
                                                        Color.White
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .size(40.dp)
                                                            .clip(CircleShape)
                                                            .background(swatchColor)
                                                            .border(
                                                                width = if (isSelected) 2.5.dp else 1.dp,
                                                                color = if (isSelected) {
                                                                    MaterialTheme.colorScheme.onSurface
                                                                } else {
                                                                    Color.Black.copy(alpha = 0.15f)
                                                                },
                                                                shape = CircleShape,
                                                            )
                                                            .semantics {
                                                                contentDescription = if (isSelected) {
                                                                    "${slot.label} selected"
                                                                } else {
                                                                    slot.label
                                                                }
                                                            }
                                                            .clickable(role = Role.Button) { viewModel.setAccentColor(slot.hex) },
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        if (isSelected) {
                                                            Icon(
                                                                imageVector = Icons.Outlined.Check,
                                                                contentDescription = null,
                                                                tint = checkTint,
                                                                modifier = Modifier.size(18.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                                ColorGridSlot.CustomRainbow -> {
                                                    val customFillColor = remember(savedAccentHex, isCustomNonPresetColor) {
                                                        if (isCustomNonPresetColor) {
                                                            CourseAccentColors.toComposeColorOrNull(savedAccentHex)
                                                        } else {
                                                            null
                                                        }
                                                    }
                                                    CustomColorRainbowSwatch(
                                                        activeCustomColor = customFillColor,
                                                        onClick = { showCustomColorDialog = true },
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

    if (showCustomColorDialog && course != null) {
        CustomCourseColorDialog(
            courseName = courseName,
            courseIcon = resolvedIcon,
            initialHex = activeHex,
            onSave = { normalizedHex ->
                showCustomColorDialog = false
                viewModel.setAccentColor(normalizedHex)
            },
            onDismiss = { showCustomColorDialog = false },
        )
    }
}

@Composable
private fun SectionStatusOrReset(
    isCustomized: Boolean,
    defaultLabel: String,
    resetLabel: String,
    onReset: () -> Unit,
) {
    // Minimum 32dp container keeps the header row identical height in both states (zero layout shift)
    // while allowing vertical growth at large system font scales.
    Box(
        modifier = Modifier.heightIn(min = 32.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        if (isCustomized) {
            Box(
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onReset)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = resetLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            Text(
                text = defaultLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun CustomColorRainbowSwatch(
    activeCustomColor: Color?,
    onClick: () -> Unit,
) {
    val surfaceBg = MaterialTheme.colorScheme.surfaceContainerLow
    if (activeCustomColor != null) {
        val checkTint = if (activeCustomColor.luminance() > 0.179f) Color(0xFF151719) else Color.White
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Brush.sweepGradient(rainbowColors))
                .clickable(role = Role.Button, onClick = onClick)
                .padding(3.5.dp)
                .clip(CircleShape)
                .background(surfaceBg)
                .padding(1.5.dp)
                .clip(CircleShape)
                .background(activeCustomColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "Custom color selected",
                tint = checkTint,
                modifier = Modifier.size(16.dp),
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Brush.sweepGradient(rainbowColors))
                .border(1.dp, Color.Black.copy(alpha = 0.14f), CircleShape)
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.28f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "Pick custom color",
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun CustomCourseColorDialog(
    courseName: String,
    courseIcon: CourseIconOption,
    initialHex: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val startArgb = remember(initialHex) {
        CourseAccentColors.parseArgbOrNull(initialHex) ?: 0xFF2563EB.toInt()
    }
    val startHsv = remember(startArgb) { CourseAccentColors.argbToHsv(startArgb) }

    var hue by rememberSaveable(initialHex) { mutableFloatStateOf(startHsv.first) }
    var saturation by rememberSaveable(initialHex) { mutableFloatStateOf(startHsv.second) }
    var value by rememberSaveable(initialHex) { mutableFloatStateOf(startHsv.third) }
    var hexInput by rememberSaveable(initialHex) { mutableStateOf(CourseAccentColors.formatHex(startArgb)) }
    var hexError by rememberSaveable(initialHex) { mutableStateOf(false) }

    fun syncFromHsv(h: Float, s: Float, v: Float) {
        hue = h.coerceIn(0f, 360f)
        saturation = s.coerceIn(0f, 1f)
        value = v.coerceIn(0f, 1f)
        val argb = CourseAccentColors.hsvToArgb(hue, saturation, value)
        hexInput = CourseAccentColors.formatHex(argb)
        hexError = false
    }

    val currentHex = CourseAccentColors.formatHex(CourseAccentColors.hsvToArgb(hue, saturation, value))
    val previewAccent = requireNotNull(rememberCourseAccent(currentHex))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom Course Color", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Compact live preview pill (logo + course name)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = previewAccent.container,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(previewAccent.accent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = courseIcon.imageVector(),
                                contentDescription = null,
                                tint = previewAccent.onAccent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        BidiText(
                            text = courseName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = previewAccent.onContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Interactive HSV Saturation x Value picker
                val pureHueColor = Color(CourseAccentColors.hsvToArgb(hue, 1f, 1f))
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .pointerInput(hue) {
                            detectTapGestures { offset ->
                                val s = (offset.x / size.width).coerceIn(0f, 1f)
                                val v = (1f - offset.y / size.height).coerceIn(0f, 1f)
                                syncFromHsv(hue, s, v)
                            }
                        }
                        .pointerInput(hue) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                val pos = change.position
                                val s = (pos.x / size.width).coerceIn(0f, 1f)
                                val v = (1f - pos.y / size.height).coerceIn(0f, 1f)
                                syncFromHsv(hue, s, v)
                            }
                        },
                ) {
                    drawRect(
                        brush = Brush.horizontalGradient(colors = listOf(Color.White, pureHueColor)),
                    )
                    drawRect(
                        brush = Brush.verticalGradient(colors = listOf(Color.Transparent, Color.Black)),
                    )
                    val cx = saturation * size.width
                    val cy = (1f - value) * size.height
                    drawCircle(
                        color = Color.White,
                        radius = 10.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.5f),
                        radius = 11.5.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }

                // Rainbow Hue Slider
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Red,
                                        Color.Yellow,
                                        Color.Green,
                                        Color.Cyan,
                                        Color.Blue,
                                        Color.Magenta,
                                        Color.Red,
                                    ),
                                ),
                            ),
                    )
                    Slider(
                        value = hue,
                        onValueChange = { nextHue -> syncFromHsv(nextHue, saturation, value) },
                        valueRange = 0f..360f,
                        colors = SliderDefaults.colors(
                            thumbColor = pureHueColor,
                            activeTrackColor = Color.Transparent,
                            inactiveTrackColor = Color.Transparent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Direct Hex input
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        val filtered = raw.filterNot { it.isWhitespace() }.take(7)
                        hexInput = filtered
                        val parsed = CourseAccentColors.parseArgbOrNull(filtered)
                        if (parsed != null) {
                            val (h, s, v) = CourseAccentColors.argbToHsv(parsed)
                            hue = h
                            saturation = s
                            value = v
                            hexError = false
                        } else {
                            hexError = true
                        }
                    },
                    label = { Text("Hex color") },
                    placeholder = { Text("#F47B20") },
                    isError = hexError,
                    supportingText = if (hexError) {
                        { Text("Enter a valid 6-digit hex (e.g. #F47B20)") }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val normalized = CourseAccentColors.normalizeHexOrNull(hexInput) ?: currentHex
                    onSave(normalized)
                },
                enabled = !hexError,
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
private fun CourseDetailsPreviewCard(
    courseName: String,
    courseNumber: String,
    teachers: String,
    accent: ResolvedCourseAccent,
    icon: CourseIconOption,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.18f
    val base = if (isDark) Color(0xFF101214) else scheme.surfaceContainerLow
    val start = accent.accent.copy(alpha = if (isDark) 0.14f else 0.08f).compositeOver(base)
    val end = accent.accent.copy(alpha = if (isDark) 0.26f else 0.16f).compositeOver(base)

    Surface(
        shape = StudyBannerShape,
        color = start,
        border = BorderStroke(1.dp, accent.accent.copy(alpha = if (isDark) 0.26f else 0.22f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.horizontalGradient(listOf(start, end)))
                .courseCoverArtwork(accent.accent)
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            StudyIcon(accent) {
                Icon(imageVector = icon.imageVector(), contentDescription = icon.label)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
                if (courseNumber.isNotBlank()) {
                    BidiText(
                        text = courseNumber,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailsSectionCard(
    title: String,
    headerTrailing: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            headerTrailing?.invoke()
        }
        Surface(
            shape = StudyCardShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun InfoRow(
    icon: ImageVector,
    label: String,
    value: String,
    supporting: String? = null,
    onCopy: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BidiText(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            if (!supporting.isNullOrBlank()) {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (onCopy != null) {
            IconButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "Copy $label",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun StaffInfoBlock(staff: List<String>) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Outlined.Person,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (staff.size > 1) "Course staff (${staff.size})" else "Course staff",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (staff.isEmpty()) {
                Text(
                    text = "Not listed in Moodle",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                staff.forEach { member ->
                    BidiText(
                        text = member,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun CourseLogoChoiceTile(
    option: CourseIconOption,
    selected: Boolean,
    accent: ResolvedCourseAccent,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tileShape = RoundedCornerShape(14.dp)
    val bgColor = if (selected) accent.container else MaterialTheme.colorScheme.surfaceContainer
    val contentTint = if (selected) accent.onContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .clip(tileShape)
            .background(bgColor)
            .then(
                if (selected) {
                    Modifier.border(1.5.dp, accent.accent, tileShape)
                } else {
                    Modifier
                },
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = option.imageVector(),
            contentDescription = option.label,
            tint = contentTint,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = option.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = contentTint,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatCourseTerm(startEpochSec: Long, endEpochSec: Long): String? {
    if (startEpochSec <= 0L) return null
    val zone = ZoneId.of("Asia/Jerusalem")
    val startStr = Instant.ofEpochSecond(startEpochSec).atZone(zone).format(termDateFormatter)
    return if (endEpochSec > startEpochSec) {
        val endStr = Instant.ofEpochSecond(endEpochSec).atZone(zone).format(termDateFormatter)
        "$startStr – $endStr"
    } else {
        "Started $startStr"
    }
}
