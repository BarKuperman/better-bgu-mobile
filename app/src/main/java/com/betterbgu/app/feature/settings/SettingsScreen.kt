package com.betterbgu.app.feature.settings

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.settings.AnnouncementNotificationScope
import com.betterbgu.app.core.settings.ThemeMode
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenApiErrorLogs: () -> Unit,
    onSignedOut: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = uiState.settings
    var showSignOutDialog by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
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
                }
            }

            item(key = "notifications") {
                SettingsSectionCard(title = "Notifications & Reminders") {
                    ListItem(
                        headlineContent = { Text("Background Announcement Alerts") },
                        supportingContent = { Text("Periodically check Moodle for new course announcements") },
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
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Check Interval",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                val intervals = listOf(
                                    30L to "30 min",
                                    60L to "1 hr",
                                    180L to "3 hr",
                                )
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    intervals.forEachIndexed { index, (mins, label) ->
                                        SegmentedButton(
                                            selected = settings.announcementCheckIntervalMinutes == mins,
                                            onClick = { viewModel.setAnnouncementCheckIntervalMinutes(mins) },
                                            shape = SegmentedButtonDefaults.itemShape(index, intervals.size),
                                            label = { Text(label) },
                                        )
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Courses to Monitor",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                val scopes = listOf(
                                    AnnouncementNotificationScope.STARRED to "Starred",
                                    AnnouncementNotificationScope.PINNED to "Pinned",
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
                SettingsSectionCard(title = "Downloads") {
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
                SettingsSectionCard(title = "BGU Moodle Account") {
                    ListItem(
                        headlineContent = { Text(uiState.username ?: "Signed in") },
                        supportingContent = { Text("Credentials encrypted on-device via Android Keystore") },
                        leadingContent = { Icon(Icons.Outlined.Person, contentDescription = null) },
                    )
                    OutlinedButton(
                        onClick = { showSignOutDialog = true },
                        enabled = !uiState.isSigningOut,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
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

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = { Text("Sign out of Better BGU?") },
            text = {
                Text("This clears your encrypted Moodle credentials, session cookies, and cached course list from this device.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        viewModel.signOut(onSignedOut)
                    },
                ) {
                    Text("Sign Out", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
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
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}
