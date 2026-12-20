package com.betterbgu.app.feature.settings

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.settings.AnnouncementNotificationScope
import com.betterbgu.app.core.settings.AppAccentColor
import com.betterbgu.app.core.settings.ThemeMode
import com.betterbgu.app.ui.theme.swatchColor
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenStorageManager: () -> Unit,
    onOpenApiErrorLogs: () -> Unit,
    onNavigateBack: (() -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = uiState.settings
    var showSignOutDialog by remember { mutableStateOf(false) }
    var showUpdatePasswordDialog by remember { mutableStateOf(false) }
    var showUpdateGezerIdDialog by remember { mutableStateOf(false) }
    var showClearGezerIdDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }

    LaunchedEffect(uiState.passwordUpdateSuccessCount) {
        if (uiState.passwordUpdateSuccessCount > 0) {
            showUpdatePasswordDialog = false
        }
    }

    LaunchedEffect(uiState.gezerIdUpdateSuccessCount) {
        if (uiState.gezerIdUpdateSuccessCount > 0) {
            showUpdateGezerIdDialog = false
        }
    }

    com.betterbgu.app.ui.theme.AppSnackbarEffect(
        event = uiState.snackbarEvent,
        onConsumed = viewModel::consumeSnackbarEvent,
        hostState = snackbarHostState,
    )

    Scaffold(
        contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
        snackbarHost = { com.betterbgu.app.ui.theme.AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    }
                },
                title = {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                    )
                },
            )
        },
    ) { innerPadding ->
        com.betterbgu.app.ui.theme.ReadableWidthContainer(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
            item(key = "appearance") {
                SettingsSectionCard(title = "Appearance") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Theme",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        val modes = listOf(
                            ThemeMode.SYSTEM to "System",
                            ThemeMode.LIGHT to "Light",
                            ThemeMode.DARK to "Dark",
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            modes.forEachIndexed { index, (mode, label) ->
                                SegmentedButton(
                                    selected = settings.themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                                    label = { Text(label) },
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Accent Color",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    "Material You"
                                } else {
                                    settings.accentColor.displayName
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Text(
                                text = "Using wallpaper colors · tap any swatch to switch",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val usingDynamic = settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                            AppAccentColor.entries.forEach { preset ->
                                val selected = !usingDynamic && settings.accentColor == preset
                                val swatch = preset.swatchColor()
                                val checkTint = if (swatch.luminance() > 0.45f) Color(0xFF151719) else Color.White
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { viewModel.setAccentColor(preset) }
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .then(
                                                if (selected) {
                                                    Modifier.border(
                                                        width = 2.dp,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        shape = CircleShape,
                                                    )
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .padding(4.dp)
                                            .clip(CircleShape)
                                            .background(swatch),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = "${preset.displayName} selected",
                                                tint = checkTint,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = preset.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        }
                    }

                    ListItem(
                        headlineContent = { Text("Pure Black AMOLED") },
                        supportingContent = { Text("True black backgrounds in dark mode") },
                        leadingContent = { Icon(Icons.Outlined.DarkMode, contentDescription = null) },
                        trailingContent = {
                            Switch(
                                checked = settings.amoledDark,
                                onCheckedChange = viewModel::setAmoledDark,
                            )
                        },
                    )

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        ListItem(
                            headlineContent = { Text("Dynamic Color (Material You)") },
                            supportingContent = { Text("Adapt palette to your wallpaper colors") },
                            leadingContent = { Icon(Icons.Outlined.Palette, contentDescription = null) },
                            trailingContent = {
                                Switch(
                                    checked = settings.dynamicColor,
                                    onCheckedChange = viewModel::setDynamicColor,
                                )
                            },
                        )
                    }
                }
            }

            item(key = "courses") {
                SettingsSectionCard(title = "Courses") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Default Course View",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        val filters = listOf(
                            CourseClassification.FAVOURITES to "Starred",
                            CourseClassification.IN_PROGRESS to "In Progress",
                            CourseClassification.ALL to "All",
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            filters.forEachIndexed { index, (filter, label) ->
                                SegmentedButton(
                                    selected = settings.defaultCourseFilter == filter,
                                    onClick = { viewModel.setDefaultCourseFilter(filter) },
                                    shape = SegmentedButtonDefaults.itemShape(index, filters.size),
                                    label = { Text(label) },
                                )
                            }
                        }
                    }

                    ListItem(
                        headlineContent = { Text("Show Continue Watching") },
                        supportingContent = { Text("Display recently watched unfinished lectures at the top of Courses") },
                        leadingContent = { Icon(Icons.Outlined.VideoLibrary, contentDescription = null) },
                        trailingContent = {
                            Switch(
                                checked = settings.showContinueWatching,
                                onCheckedChange = viewModel::setShowContinueWatching,
                            )
                        },
                    )
                }
            }

            item(key = "notifications") {
                var customIntervalTarget by remember { mutableStateOf<String?>(null) }

                SettingsSectionCard(title = "Notifications & Reminders") {
                    // 1. Course Announcements
                    ListItem(
                        headlineContent = { Text("Background Announcement Alerts") },
                        supportingContent = {
                            Text(
                                if (settings.announcementNotificationsEnabled) {
                                    "Checks every ${com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.formatIntervalLabel(settings.announcementCheckIntervalMinutes)}"
                                } else {
                                    "Periodically check Moodle for new course announcements"
                                },
                            )
                        },
                        leadingContent = { Icon(Icons.Outlined.NotificationsActive, contentDescription = null) },
                        trailingContent = {
                            Switch(
                                checked = settings.announcementNotificationsEnabled,
                                onCheckedChange = viewModel::setAnnouncementNotificationsEnabled,
                            )
                        },
                    )

                    AnimatedVisibility(visible = settings.announcementNotificationsEnabled) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            IntervalSelectorBlock(
                                title = "Announcement Check Interval",
                                currentMinutes = settings.announcementCheckIntervalMinutes,
                                onSelectMinutes = viewModel::setAnnouncementCheckIntervalMinutes,
                                onOpenCustom = { customIntervalTarget = "announcements" },
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Courses to Monitor",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                val scopes = listOf(
                                    AnnouncementNotificationScope.STARRED to "Starred",
                                    AnnouncementNotificationScope.IN_PROGRESS to "In Progress",
                                )
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    scopes.forEachIndexed { index, (scope, label) ->
                                        SegmentedButton(
                                            selected = settings.announcementNotificationScope == scope,
                                            onClick = { viewModel.setAnnouncementNotificationScope(scope) },
                                            shape = SegmentedButtonDefaults.itemShape(index, scopes.size),
                                            label = { Text(label) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2. Watched Forums (independent toggle & custom interval)
                    ListItem(
                        headlineContent = { Text("Background Forum Checks") },
                        supportingContent = {
                            Text(
                                if (settings.forumNotificationsEnabled) {
                                    "Checks watched forums & threads every ${com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.formatIntervalLabel(settings.forumCheckIntervalMinutes)}"
                                } else {
                                    "Paused — watched forums and threads will not check in the background"
                                },
                            )
                        },
                        leadingContent = { Icon(Icons.Outlined.Forum, contentDescription = null) },
                        trailingContent = {
                            Switch(
                                checked = settings.forumNotificationsEnabled,
                                onCheckedChange = viewModel::setForumNotificationsEnabled,
                            )
                        },
                    )

                    AnimatedVisibility(visible = settings.forumNotificationsEnabled) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            IntervalSelectorBlock(
                                title = "Forum Check Interval",
                                currentMinutes = settings.forumCheckIntervalMinutes,
                                onSelectMinutes = viewModel::setForumCheckIntervalMinutes,
                                onOpenCustom = { customIntervalTarget = "forums" },
                            )
                        }
                    }

                    // 3. Grade Update Alerts (independent toggle, custom interval & course scope)
                    ListItem(
                        headlineContent = { Text("Grade Update Alerts") },
                        supportingContent = {
                            Text(
                                if (settings.gradeNotificationsEnabled) {
                                    "Checks for new grades & feedback every ${com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.formatIntervalLabel(settings.gradeCheckIntervalMinutes)}"
                                } else {
                                    "Periodically check Moodle for newly published grades & TA feedback"
                                },
                            )
                        },
                        leadingContent = { Icon(Icons.Outlined.Grade, contentDescription = null) },
                        trailingContent = {
                            Switch(
                                checked = settings.gradeNotificationsEnabled,
                                onCheckedChange = viewModel::setGradeNotificationsEnabled,
                            )
                        },
                    )

                    AnimatedVisibility(visible = settings.gradeNotificationsEnabled) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            IntervalSelectorBlock(
                                title = "Grade Check Interval",
                                currentMinutes = settings.gradeCheckIntervalMinutes,
                                onSelectMinutes = viewModel::setGradeCheckIntervalMinutes,
                                onOpenCustom = { customIntervalTarget = "grades" },
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Courses to Monitor",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                val scopes = listOf(
                                    AnnouncementNotificationScope.STARRED to "Starred",
                                    AnnouncementNotificationScope.IN_PROGRESS to "In Progress",
                                )
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    scopes.forEachIndexed { index, (scope, label) ->
                                        SegmentedButton(
                                            selected = settings.gradeNotificationScope == scope,
                                            onClick = { viewModel.setGradeNotificationScope(scope) },
                                            shape = SegmentedButtonDefaults.itemShape(index, scopes.size),
                                            label = { Text(label) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. Quiet Hours (Mute at Night 00:00 - 06:00)
                    ListItem(
                        headlineContent = { Text("Mute at Night (00:00 – 06:00)") },
                        supportingContent = {
                            Text("Skip background Moodle checks and alerts overnight; catches up after 06:00")
                        },
                        leadingContent = { Icon(Icons.Outlined.Bedtime, contentDescription = null) },
                        trailingContent = {
                            Switch(
                                checked = settings.quietHoursEnabled,
                                onCheckedChange = viewModel::setQuietHoursEnabled,
                            )
                        },
                    )

                    // 5. Local Assignment Due Reminders
                    ListItem(
                        headlineContent = { Text("Assignment Due Reminders") },
                        supportingContent = { Text("Local reminders from cached deadlines (0 background Moodle requests)") },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.EventNote,
                                contentDescription = null,
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = settings.assignmentRemindersEnabled,
                                onCheckedChange = viewModel::setAssignmentRemindersEnabled,
                            )
                        },
                    )

                    AnimatedVisibility(visible = settings.assignmentRemindersEnabled) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Remind Me Before Deadline",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            val leadTimes = listOf(
                                6 to "6h",
                                24 to "24h",
                                48 to "48h",
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                leadTimes.forEachIndexed { index, (hours, label) ->
                                    SegmentedButton(
                                        selected = settings.assignmentReminderHoursBefore == hours,
                                        onClick = { viewModel.setAssignmentReminderHoursBefore(hours) },
                                        shape = SegmentedButtonDefaults.itemShape(index, leadTimes.size),
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }
                    }
                }

                if (customIntervalTarget != null) {
                    val dialogTitle = when (customIntervalTarget) {
                        "forums" -> "Custom Forum Interval"
                        "grades" -> "Custom Grade Check Interval"
                        else -> "Custom Announcement Interval"
                    }
                    val dialogInitialMinutes = when (customIntervalTarget) {
                        "forums" -> settings.forumCheckIntervalMinutes
                        "grades" -> settings.gradeCheckIntervalMinutes
                        else -> settings.announcementCheckIntervalMinutes
                    }
                    CustomIntervalDialog(
                        title = dialogTitle,
                        initialMinutes = dialogInitialMinutes,
                        onConfirm = { totalMinutes ->
                            when (customIntervalTarget) {
                                "forums" -> viewModel.setForumCheckIntervalMinutes(totalMinutes)
                                "grades" -> viewModel.setGradeCheckIntervalMinutes(totalMinutes)
                                else -> viewModel.setAnnouncementCheckIntervalMinutes(totalMinutes)
                            }
                            customIntervalTarget = null
                        },
                        onDismiss = { customIntervalTarget = null },
                    )
                }
            }

            item(key = "playback") {
                SettingsSectionCard(title = "Playback") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Outlined.Speed, contentDescription = null)
                                Text("Default Playback Speed", fontWeight = FontWeight.Medium)
                            }
                            Text(
                                text = String.format("%.2f×", settings.defaultPlaybackSpeed),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Slider(
                            value = settings.defaultPlaybackSpeed,
                            onValueChange = { raw ->
                                val stepped = ((raw * 4f).roundToInt() / 4f).coerceIn(0.5f, 3.0f)
                                viewModel.setDefaultSpeed(stepped)
                            },
                            valueRange = 0.5f..3.0f,
                            steps = 9,
                        )
                    }

                    ListItem(
                        headlineContent = { Text("Captions Enabled by Default") },
                        supportingContent = { Text("Automatically show Hebrew / available WebVTT subtitles") },
                        leadingContent = { Icon(Icons.Outlined.ClosedCaption, contentDescription = null) },
                        trailingContent = {
                            Switch(
                                checked = settings.captionsDefault,
                                onCheckedChange = viewModel::setCaptionsDefault,
                            )
                        },
                    )
                }
            }

            item(key = "downloads") {
                SettingsSectionCard(title = "Downloads & Storage") {
                    ListItem(
                        headlineContent = { Text("Wi-Fi Only Downloads") },
                        supportingContent = { Text("Ask before downloading lectures over mobile data") },
                        leadingContent = { Icon(Icons.Outlined.Wifi, contentDescription = null) },
                        trailingContent = {
                            Switch(
                                checked = settings.wifiOnlyDownloads,
                                onCheckedChange = viewModel::setWifiOnlyDownloads,
                            )
                        },
                    )
                    ListItem(
                        headlineContent = { Text("Storage & Offline Data") },
                        supportingContent = {
                            Text(
                                if (uiState.totalOfflineBytes > 0L) {
                                    "${com.betterbgu.app.core.storage.formatStorageBytes(uiState.totalOfflineBytes)} used · Manage per-course downloads"
                                } else {
                                    "Manage per-course offline videos, files & cache"
                                },
                            )
                        },
                        leadingContent = { Icon(Icons.Outlined.Storage, contentDescription = null) },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                        },
                        modifier = Modifier.clickable(onClick = onOpenStorageManager),
                    )
                }
            }

            item(key = "diagnostics") {
                SettingsSectionCard(title = "Diagnostics") {
                    ListItem(
                        headlineContent = { Text("REST API Error Logs") },
                        supportingContent = {
                            Text(
                                if (uiState.apiErrorCount == 0) {
                                    "No failed REST API calls recorded"
                                } else {
                                    "${uiState.apiErrorCount} failed REST call(s) recorded"
                                },
                            )
                        },
                        leadingContent = { Icon(Icons.Outlined.BugReport, contentDescription = null) },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                        },
                        modifier = Modifier.clickable(onClick = onOpenApiErrorLogs),
                    )
                }
            }

            item(key = "account") {
                SettingsSectionCard(title = "BGU Account") {
                    ListItem(
                        headlineContent = { Text(uiState.username ?: "Signed in") },
                        supportingContent = { Text("Credentials encrypted on-device via Android Keystore") },
                        leadingContent = { Icon(Icons.Outlined.Person, contentDescription = null) },
                    )
                    ListItem(
                        headlineContent = { Text("BGU ID / Passport (Exams)") },
                        supportingContent = {
                            Text(
                                if (uiState.hasGezerId) {
                                    "Saved (encrypted) · Used for BGU Gezer exam grades & scans"
                                } else {
                                    "Not set · Required to load BGU Gezer exam grades & scans"
                                },
                            )
                        },
                        leadingContent = { Icon(Icons.Outlined.Badge, contentDescription = null) },
                        trailingContent = {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = {
                                        viewModel.clearUpdateGezerIdError()
                                        showUpdateGezerIdDialog = true
                                    },
                                    enabled = !uiState.isSigningOut && !uiState.isUpdatingGezerId,
                                ) {
                                    Text(if (uiState.hasGezerId) "Update" else "Set")
                                }
                                if (uiState.hasGezerId) {
                                    TextButton(
                                        onClick = { showClearGezerIdDialog = true },
                                        enabled = !uiState.isSigningOut && !uiState.isUpdatingGezerId,
                                    ) {
                                        Text("Clear", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        },
                    )
                    FilledTonalButton(
                        onClick = {
                            viewModel.clearUpdatePasswordError()
                            showUpdatePasswordDialog = true
                        },
                        enabled = !uiState.isSigningOut && !uiState.isUpdatingPassword && !uiState.isUpdatingGezerId,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
                    ) {
                        Icon(Icons.Outlined.Lock, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Update Password")
                    }
                    OutlinedButton(
                        onClick = { showSignOutDialog = true },
                        enabled = !uiState.isSigningOut && !uiState.isUpdatingPassword && !uiState.isUpdatingGezerId,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null)
                        Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                        Text(if (uiState.isSigningOut) "Signing out..." else "Sign Out")
                    }
                }
            }

            item(key = "about") {
                Text(
                    text = "Better BGU v1.0.0 · Native Android client for BGU Moodle",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
        }
        }
    }

    if (showUpdateGezerIdDialog) {
        UpdateGezerIdDialog(
            hasExistingId = uiState.hasGezerId,
            isUpdating = uiState.isUpdatingGezerId,
            errorMessage = uiState.updateGezerIdError,
            onDismiss = {
                if (!uiState.isUpdatingGezerId) {
                    viewModel.clearUpdateGezerIdError()
                    showUpdateGezerIdDialog = false
                }
            },
            onInputChanged = viewModel::clearUpdateGezerIdError,
            onConfirm = viewModel::updateGezerId,
        )
    }

    if (showClearGezerIdDialog) {
        AlertDialog(
            onDismissRequest = { showClearGezerIdDialog = false },
            title = { Text("Clear BGU ID & cached exams?") },
            text = {
                Text(
                    "Removes your stored BGU ID, Gezer session cookie, cached exam grades, and downloaded exam scan PDFs from this device. Your Moodle account, courses, and downloads will stay signed in.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearGezerIdDialog = false
                        viewModel.clearGezerIdAndExams()
                    },
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearGezerIdDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showUpdatePasswordDialog) {
        UpdatePasswordDialog(
            username = uiState.username,
            isUpdating = uiState.isUpdatingPassword,
            errorMessage = uiState.updatePasswordError,
            onDismiss = {
                if (!uiState.isUpdatingPassword) {
                    viewModel.clearUpdatePasswordError()
                    showUpdatePasswordDialog = false
                }
            },
            onPasswordInputChanged = viewModel::clearUpdatePasswordError,
            onConfirm = viewModel::updatePassword,
        )
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { if (!uiState.isSigningOut) showSignOutDialog = false },
            title = { Text("Sign out of Better BGU?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Signing out removes all account data and app-private downloads from this device:")
                    Text(
                        text = buildString {
                            append("• Encrypted credentials, mobile token, and Moodle session cookies\n")
                            append("• Cached courses, grades, announcements, forums, assignments, quizzes, and Zoom links\n")
                            append("• Watch progress, watchlist, course accent colors, and muted deadlines\n")
                            append("• Active downloads and all app-private offline videos, subtitles, and course files")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (uiState.totalOfflineBytes > 0L || uiState.activeDownloadCount > 0) {
                        val summaryParts = buildList {
                            if (uiState.totalOfflineBytes > 0L) {
                                add("${com.betterbgu.app.core.storage.formatStorageBytes(uiState.totalOfflineBytes)} of offline videos & files will be deleted")
                            }
                            if (uiState.activeDownloadCount > 0) {
                                val count = uiState.activeDownloadCount
                                add("$count queued or active download${if (count == 1) "" else "s"} will be cancelled")
                            }
                        }
                        Text(
                            text = summaryParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        text = "Files you already exported to your device's Movies or Downloads folders will not be removed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !uiState.isSigningOut,
                    onClick = {
                        showSignOutDialog = false
                        viewModel.signOut()
                    },
                ) {
                    Text("Sign Out", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !uiState.isSigningOut,
                    onClick = { showSignOutDialog = false },
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun UpdateGezerIdDialog(
    hasExistingId: Boolean,
    isUpdating: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onInputChanged: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var idNumber by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (hasExistingId) "Update BGU ID" else "Set BGU ID") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Enter your Israeli ID or passport number (ת.ז./דרכון) to verify and connect BGU Gezer Exam Grades & Scans. Stored encrypted on-device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = idNumber,
                    onValueChange = { value ->
                        if (value.length <= 16) {
                            idNumber = value
                            onInputChanged()
                        }
                    },
                    label = { Text("BGU ID / Passport") },
                    leadingIcon = { Icon(Icons.Outlined.Badge, contentDescription = null) },
                    singleLine = true,
                    enabled = !isUpdating,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (!isUpdating && idNumber.isNotBlank()) {
                                onConfirm(idNumber)
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
                AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        com.betterbgu.app.ui.theme.BidiText(
                            text = errorMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isUpdating && idNumber.isNotBlank(),
                onClick = { onConfirm(idNumber) },
            ) {
                if (isUpdating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Verifying...")
                } else {
                    Text(if (hasExistingId) "Update" else "Verify & Save")
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isUpdating,
                onClick = onDismiss,
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun UpdatePasswordDialog(
    username: String?,
    isUpdating: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onPasswordInputChanged: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var newPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update BGU Password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (!username.isNullOrBlank()) {
                        "Verify your new password for $username. Your offline videos, files, watch progress, and settings will be kept."
                    } else {
                        "Verify your new BGU password. Your offline videos, files, watch progress, and settings will be kept."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = {
                        newPassword = it
                        onPasswordInputChanged()
                    },
                    label = { Text("New Password") },
                    leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                    trailingIcon = {
                        IconButton(
                            onClick = { passwordVisible = !passwordVisible },
                            enabled = !isUpdating,
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) {
                                    Icons.Outlined.VisibilityOff
                                } else {
                                    Icons.Outlined.Visibility
                                },
                                contentDescription = if (passwordVisible) "Hide password" else "Show password",
                            )
                        }
                    },
                    singleLine = true,
                    enabled = !isUpdating,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (!isUpdating && newPassword.isNotBlank()) {
                                onConfirm(newPassword)
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
                AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isUpdating && newPassword.isNotBlank(),
                onClick = { onConfirm(newPassword) },
            ) {
                if (isUpdating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Verifying...")
                } else {
                    Text("Update")
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isUpdating,
                onClick = onDismiss,
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            shape = com.betterbgu.app.ui.theme.StudyCardShape,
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
private fun IntervalSelectorBlock(
    title: String,
    currentMinutes: Long,
    onSelectMinutes: (Long) -> Unit,
    onOpenCustom: () -> Unit,
) {
    val presets = listOf(15L to "15m", 30L to "30m", 60L to "1h", 180L to "3h")
    val isCustom = presets.none { it.first == currentMinutes }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.formatIntervalLabel(currentMinutes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            presets.forEach { (mins, label) ->
                androidx.compose.material3.FilterChip(
                    selected = currentMinutes == mins,
                    onClick = { onSelectMinutes(mins) },
                    label = { Text(label, maxLines = 1, softWrap = false) },
                )
            }
            androidx.compose.material3.FilterChip(
                selected = isCustom,
                onClick = onOpenCustom,
                label = { Text("Custom", maxLines = 1, softWrap = false) },
            )
        }
    }
}

@Composable
private fun CustomIntervalDialog(
    title: String,
    initialMinutes: Long,
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var hoursText by remember(initialMinutes) { mutableStateOf((initialMinutes / 60L).toString()) }
    var minutesText by remember(initialMinutes) { mutableStateOf((initialMinutes % 60L).toString()) }
    val parsedHours = hoursText.toLongOrNull() ?: 0L
    val parsedMinutes = minutesText.toLongOrNull() ?: 0L
    val totalMinutes = parsedHours * 60L + parsedMinutes
    val isValid = totalMinutes >= com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.MIN_INTERVAL_MINUTES &&
        totalMinutes <= com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.MAX_INTERVAL_MINUTES

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter any interval from 15 minutes up to 7 days (15 min is Android's minimum for periodic background sync).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    androidx.compose.material3.OutlinedTextField(
                        value = hoursText,
                        onValueChange = { hoursText = it.filter(Char::isDigit).take(3) },
                        label = { Text("Hours") },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    androidx.compose.material3.OutlinedTextField(
                        value = minutesText,
                        onValueChange = { minutesText = it.filter(Char::isDigit).take(4) },
                        label = { Text("Minutes") },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (!isValid) {
                    Text(
                        text = "Total interval must be between 15 minutes and 7 days (168 hours).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(totalMinutes) },
                enabled = isValid,
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }
        },
    )
}
