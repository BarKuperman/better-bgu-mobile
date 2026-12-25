package com.betterbgu.app.core.settings

import android.content.Context
import com.betterbgu.app.core.notifications.AnnouncementCheck
import com.betterbgu.app.core.notifications.AnnouncementAnalysis
import com.betterbgu.app.core.notifications.ForumSample
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.betterbgu.app.core.network.CourseClassification
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class AppAccentColor(val displayName: String) {
    BGU_ORANGE("BGU Orange"),
    LIME("Lime"),
    INDIGO("Indigo"),
    BLUE("Blue"),
    TEAL("Teal"),
    VIOLET("Violet"),
    ROSE("Rose");

    companion object {
        fun fromStoredName(raw: String?): AppAccentColor =
            raw?.let { name -> entries.firstOrNull { it.name == name } } ?: BGU_ORANGE
    }
}

enum class AnnouncementNotificationScope {
    STARRED,
    SELECTED,
    IN_PROGRESS;

    companion object {
        fun fromStoredName(raw: String?): AnnouncementNotificationScope = when (raw) {
            IN_PROGRESS.name -> IN_PROGRESS
            STARRED.name, "PINNED" -> STARRED
            else -> STARRED
        }
    }
}

enum class ExportFolderMode(val displayName: String) {
    APP_FOLDER("BetterBGU folder"),
    DIRECT("Downloads"),
    ;

    companion object {
        fun fromStoredName(raw: String?): ExportFolderMode =
            raw?.let { name -> entries.firstOrNull { it.name == name } } ?: APP_FOLDER
    }
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val amoledDark: Boolean = false,
    val dynamicColor: Boolean = false,
    val accentColor: AppAccentColor = AppAccentColor.BGU_ORANGE,
    val defaultCourseFilter: CourseClassification = CourseClassification.FAVOURITES,
    val showContinueWatching: Boolean = true,
    val continueWatchingDismissedAtMs: Long = 0L,
    val defaultPlaybackSpeed: Float = 1.0f,
    val wifiOnlyDownloads: Boolean = true,
    val exportFolderMode: ExportFolderMode = ExportFolderMode.APP_FOLDER,
    val captionsDefault: Boolean = true,
    val hideSpeakerNames: Boolean = true,
    val defaultAudioBoostPercent: Int = 100,
    val announcementNotificationsEnabled: Boolean = false,
    val announcementCheckIntervalMinutes: Long = 60L,
    val recentChecks: List<AnnouncementCheck> = emptyList(),
    val selectedAnnouncementCourses: Set<Long>? = null,
    val announcementNotificationScope: AnnouncementNotificationScope = AnnouncementNotificationScope.STARRED,
    val forumNotificationsEnabled: Boolean = true,
    val forumCheckIntervalMinutes: Long = 60L,
    val gradeNotificationsEnabled: Boolean = false,
    val gradeCheckIntervalMinutes: Long = 60L,
    val gradeNotificationScope: AnnouncementNotificationScope = AnnouncementNotificationScope.STARRED,
    val quietHoursEnabled: Boolean = false,
    val assignmentRemindersEnabled: Boolean = false,
    val assignmentReminderHoursBefore: Int = 24,
)

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "better_bgu_settings",
)

class SettingsRepository(
    private val context: Context,
) {
    private val updateKey = stringPreferencesKey("app_update_preferences")

    internal suspend fun readUpdatePreferences(): String? = context.settingsDataStore.data.first()[updateKey]

    internal suspend fun saveUpdatePreferences(value: String) {
        context.settingsDataStore.edit { it[updateKey] = value }
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            themeMode = prefs[KEY_THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            amoledDark = prefs[KEY_AMOLED_DARK] ?: false,
            dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: false,
            accentColor = AppAccentColor.fromStoredName(prefs[KEY_ACCENT_COLOR]),
            defaultCourseFilter = prefs[KEY_DEFAULT_COURSE_FILTER]
                ?.let { runCatching { CourseClassification.valueOf(it) }.getOrNull() }
                ?: CourseClassification.FAVOURITES,
            showContinueWatching = prefs[KEY_SHOW_CONTINUE_WATCHING] ?: true,
            continueWatchingDismissedAtMs = (prefs[KEY_CONTINUE_WATCHING_DISMISSED_AT_MS] ?: 0L).coerceAtLeast(0L),
            defaultPlaybackSpeed = (prefs[KEY_DEFAULT_SPEED] ?: 1.0f).coerceIn(0.5f, 3.0f),
            wifiOnlyDownloads = prefs[KEY_WIFI_ONLY] ?: true,
            exportFolderMode = ExportFolderMode.fromStoredName(prefs[KEY_EXPORT_FOLDER_MODE]),
            captionsDefault = prefs[KEY_CAPTIONS_DEFAULT] ?: true,
            hideSpeakerNames = prefs[KEY_HIDE_SPEAKER_NAMES] ?: true,
            defaultAudioBoostPercent = (prefs[KEY_AUDIO_BOOST] ?: 100).coerceIn(100, 300),
            announcementNotificationsEnabled = prefs[KEY_ANNOUNCEMENT_NOTIFS_ENABLED] ?: false,
            announcementCheckIntervalMinutes = com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.clampIntervalMinutes(
                prefs[KEY_ANNOUNCEMENT_INTERVAL_MIN] ?: 60L,
            ),
            recentChecks = AnnouncementCheck.history(prefs[KEY_CHECKS]),
            selectedAnnouncementCourses = prefs[KEY_SELECTED_COURSES]?.mapNotNull { it.toLongOrNull() }?.toSet(),
            announcementNotificationScope = if (prefs[KEY_ANNOUNCEMENT_SCOPE] == AnnouncementNotificationScope.SELECTED.name) {
                AnnouncementNotificationScope.SELECTED
            } else AnnouncementNotificationScope.fromStoredName(prefs[KEY_ANNOUNCEMENT_SCOPE]),
            forumNotificationsEnabled = prefs[KEY_FORUM_NOTIFS_ENABLED] ?: true,
            forumCheckIntervalMinutes = com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.clampIntervalMinutes(
                prefs[KEY_FORUM_INTERVAL_MIN] ?: (prefs[KEY_ANNOUNCEMENT_INTERVAL_MIN] ?: 60L),
            ),
            gradeNotificationsEnabled = prefs[KEY_GRADE_NOTIFS_ENABLED] ?: false,
            gradeCheckIntervalMinutes = com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.clampIntervalMinutes(
                prefs[KEY_GRADE_INTERVAL_MIN] ?: 60L,
            ),
            gradeNotificationScope = AnnouncementNotificationScope.fromStoredName(prefs[KEY_GRADE_SCOPE]),
            quietHoursEnabled = prefs[KEY_QUIET_HOURS_ENABLED] ?: false,
            assignmentRemindersEnabled = prefs[KEY_ASSIGNMENT_REMINDERS_ENABLED] ?: false,
            assignmentReminderHoursBefore = (prefs[KEY_ASSIGNMENT_REMINDER_HOURS] ?: 24).coerceIn(3, 72),
        )
    }

    suspend fun currentSettings(): AppSettings = settingsFlow.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setAmoledDark(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_AMOLED_DARK] = enabled }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setAccentColor(color: AppAccentColor) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_ACCENT_COLOR] = color.name
            prefs[KEY_DYNAMIC_COLOR] = false
        }
    }

    suspend fun setDefaultCourseFilter(filter: CourseClassification) {
        context.settingsDataStore.edit { it[KEY_DEFAULT_COURSE_FILTER] = filter.name }
    }

    suspend fun setShowContinueWatching(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_SHOW_CONTINUE_WATCHING] = enabled
            if (enabled) {
                prefs[KEY_CONTINUE_WATCHING_DISMISSED_AT_MS] = 0L
            }
        }
    }

    suspend fun setContinueWatchingDismissedAtMs(timestampMs: Long) {
        context.settingsDataStore.edit {
            it[KEY_CONTINUE_WATCHING_DISMISSED_AT_MS] = timestampMs.coerceAtLeast(0L)
        }
    }

    suspend fun setDefaultPlaybackSpeed(speed: Float) {
        context.settingsDataStore.edit {
            it[KEY_DEFAULT_SPEED] = speed.coerceIn(0.5f, 3.0f)
        }
    }

    suspend fun setWifiOnlyDownloads(wifiOnly: Boolean) {
        context.settingsDataStore.edit { it[KEY_WIFI_ONLY] = wifiOnly }
    }

    suspend fun setExportFolderMode(mode: ExportFolderMode) {
        context.settingsDataStore.edit { it[KEY_EXPORT_FOLDER_MODE] = mode.name }
    }

    suspend fun setCaptionsDefault(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_CAPTIONS_DEFAULT] = enabled }
    }

    suspend fun setHideSpeakerNames(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_HIDE_SPEAKER_NAMES] = enabled }
    }

    suspend fun setDefaultAudioBoostPercent(percent: Int) {
        context.settingsDataStore.edit {
            it[KEY_AUDIO_BOOST] = percent.coerceIn(100, 300)
        }
    }

    suspend fun setAnnouncementNotificationsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_ANNOUNCEMENT_NOTIFS_ENABLED] = enabled }
    }

    suspend fun setAnnouncementCheckIntervalMinutes(minutes: Long) {
        context.settingsDataStore.edit {
            it[KEY_ANNOUNCEMENT_INTERVAL_MIN] =
                com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.clampIntervalMinutes(minutes)
        }
    }

    suspend fun saveSelectedCourses(ids: Set<Long>) {
        context.settingsDataStore.edit {
            it[KEY_SELECTED_COURSES] = ids.map(Long::toString).toSet()
            it[KEY_ANNOUNCEMENT_SCOPE] = AnnouncementNotificationScope.SELECTED.name
        }
    }

    val analysis = context.settingsDataStore.data.map { AnnouncementAnalysis.decode(it[KEY_ANALYSIS]) }

    suspend fun resetAnalysis() {
        context.settingsDataStore.edit { it.remove(KEY_ANALYSIS) }
    }

    suspend fun recordCheck(check: AnnouncementCheck, samples: Map<Long, ForumSample> = emptyMap()) {
        context.settingsDataStore.edit {
            it[KEY_CHECKS] = AnnouncementCheck.append(it[KEY_CHECKS], check)
            if (samples.isNotEmpty()) {
                it[KEY_ANALYSIS] = AnnouncementAnalysis.decode(it[KEY_ANALYSIS]).record(check.time, samples).encode()
            }
        }
    }

    suspend fun clearAnnouncementPreferences() {
        context.settingsDataStore.edit {
            it.remove(KEY_SELECTED_COURSES)
            it.remove(KEY_CHECKS)
            it.remove(KEY_ANALYSIS)
            if (it[KEY_ANNOUNCEMENT_SCOPE] == AnnouncementNotificationScope.SELECTED.name) {
                it.remove(KEY_ANNOUNCEMENT_SCOPE)
            }
        }
    }

    suspend fun setAnnouncementNotificationScope(scope: AnnouncementNotificationScope) {
        context.settingsDataStore.edit { it[KEY_ANNOUNCEMENT_SCOPE] = scope.name }
    }

    suspend fun setForumNotificationsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_FORUM_NOTIFS_ENABLED] = enabled }
    }

    suspend fun setForumCheckIntervalMinutes(minutes: Long) {
        context.settingsDataStore.edit {
            it[KEY_FORUM_INTERVAL_MIN] =
                com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.clampIntervalMinutes(minutes)
        }
    }

    suspend fun setGradeNotificationsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_GRADE_NOTIFS_ENABLED] = enabled }
    }

    suspend fun setGradeCheckIntervalMinutes(minutes: Long) {
        context.settingsDataStore.edit {
            it[KEY_GRADE_INTERVAL_MIN] =
                com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.clampIntervalMinutes(minutes)
        }
    }

    suspend fun setGradeNotificationScope(scope: AnnouncementNotificationScope) {
        context.settingsDataStore.edit { it[KEY_GRADE_SCOPE] = scope.name }
    }

    suspend fun setQuietHoursEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_QUIET_HOURS_ENABLED] = enabled }
    }

    suspend fun setAssignmentRemindersEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_ASSIGNMENT_REMINDERS_ENABLED] = enabled }
    }

    suspend fun setAssignmentReminderHoursBefore(hours: Int) {
        context.settingsDataStore.edit { it[KEY_ASSIGNMENT_REMINDER_HOURS] = hours.coerceIn(3, 72) }
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_AMOLED_DARK = booleanPreferencesKey("amoled_dark")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val KEY_ACCENT_COLOR = stringPreferencesKey("accent_color")
        private val KEY_DEFAULT_COURSE_FILTER = stringPreferencesKey("default_course_filter")
        private val KEY_SHOW_CONTINUE_WATCHING = booleanPreferencesKey("show_continue_watching")
        private val KEY_CONTINUE_WATCHING_DISMISSED_AT_MS = longPreferencesKey("continue_watching_dismissed_at_ms")
        private val KEY_DEFAULT_SPEED = floatPreferencesKey("default_playback_speed")
        private val KEY_WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
        private val KEY_EXPORT_FOLDER_MODE = stringPreferencesKey("export_folder_mode")
        private val KEY_CAPTIONS_DEFAULT = booleanPreferencesKey("captions_default")
        private val KEY_HIDE_SPEAKER_NAMES = booleanPreferencesKey("hide_speaker_names")
        private val KEY_AUDIO_BOOST = intPreferencesKey("default_audio_boost_percent")
        private val KEY_ANNOUNCEMENT_NOTIFS_ENABLED = booleanPreferencesKey("announcement_notifs_enabled")
        private val KEY_ANNOUNCEMENT_INTERVAL_MIN = longPreferencesKey("announcement_interval_min")
        private val KEY_ANALYSIS = stringPreferencesKey("announcement_analysis")
        private val KEY_CHECKS = stringPreferencesKey("recent_announcement_checks")
        private val KEY_SELECTED_COURSES = stringSetPreferencesKey("announcement_course_ids")
        private val KEY_ANNOUNCEMENT_SCOPE = stringPreferencesKey("announcement_scope")
        private val KEY_FORUM_NOTIFS_ENABLED = booleanPreferencesKey("forum_notifs_enabled")
        private val KEY_FORUM_INTERVAL_MIN = longPreferencesKey("forum_interval_min")
        private val KEY_GRADE_NOTIFS_ENABLED = booleanPreferencesKey("grade_notifs_enabled")
        private val KEY_GRADE_INTERVAL_MIN = longPreferencesKey("grade_interval_min")
        private val KEY_GRADE_SCOPE = stringPreferencesKey("grade_scope")
        private val KEY_QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        private val KEY_ASSIGNMENT_REMINDERS_ENABLED = booleanPreferencesKey("assignment_reminders_enabled")
        private val KEY_ASSIGNMENT_REMINDER_HOURS = intPreferencesKey("assignment_reminder_hours")
    }
}
