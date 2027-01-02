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
import com.betterbgu.app.core.bgu4u.BguCampus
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

enum class AcademicYearFormat(val displayName: String) {
    HEBREW("תשפ\"ה"),
    GREGORIAN("2025"),
    ;

    companion object {
        fun fromStoredName(raw: String?): AcademicYearFormat =
            raw?.let { name -> entries.firstOrNull { it.name == name } } ?: HEBREW
    }
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val amoledDark: Boolean = false,
    val dynamicColor: Boolean = false,
    val accentColor: AppAccentColor = AppAccentColor.BGU_ORANGE,
    val academicYearFormat: AcademicYearFormat = AcademicYearFormat.HEBREW,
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
    val bguCampusOverride: BguCampus? = null,
    val detectedBguCampus: BguCampus? = null,
) {
    val effectiveBguCampus: BguCampus
        get() = bguCampusOverride ?: detectedBguCampus ?: BguCampus.BEER_SHEVA
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "better_bgu_settings",
)

class SettingsRepository internal constructor(
    private val dataStore: DataStore<Preferences>,
) {
    constructor(context: Context) : this(context.settingsDataStore)

    private val updateKey = stringPreferencesKey("app_update_preferences")

    internal suspend fun readUpdatePreferences(): String? = dataStore.data.first()[updateKey]

    internal suspend fun saveUpdatePreferences(value: String) {
        dataStore.edit { it[updateKey] = value }
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            themeMode = prefs[KEY_THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            amoledDark = prefs[KEY_AMOLED_DARK] ?: false,
            dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: false,
            accentColor = AppAccentColor.fromStoredName(prefs[KEY_ACCENT_COLOR]),
            academicYearFormat = AcademicYearFormat.fromStoredName(prefs[KEY_ACADEMIC_YEAR_FORMAT]),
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
            bguCampusOverride = BguCampus.fromStoredSlug(prefs[KEY_HISTORICAL_SELECTED_CAMPUS]),
            detectedBguCampus = BguCampus.fromStoredSlug(prefs[KEY_BGU4U_DETECTED_CAMPUS]),
        )
    }

    suspend fun currentSettings(): AppSettings = settingsFlow.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setAmoledDark(enabled: Boolean) {
        dataStore.edit { it[KEY_AMOLED_DARK] = enabled }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setAccentColor(color: AppAccentColor) {
        dataStore.edit { prefs ->
            prefs[KEY_ACCENT_COLOR] = color.name
            prefs[KEY_DYNAMIC_COLOR] = false
        }
    }

    suspend fun setAcademicYearFormat(format: AcademicYearFormat) {
        dataStore.edit { it[KEY_ACADEMIC_YEAR_FORMAT] = format.name }
    }

    suspend fun setDefaultCourseFilter(filter: CourseClassification) {
        dataStore.edit { it[KEY_DEFAULT_COURSE_FILTER] = filter.name }
    }

    suspend fun setShowContinueWatching(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_SHOW_CONTINUE_WATCHING] = enabled
            if (enabled) {
                prefs[KEY_CONTINUE_WATCHING_DISMISSED_AT_MS] = 0L
            }
        }
    }

    suspend fun setContinueWatchingDismissedAtMs(timestampMs: Long) {
        dataStore.edit {
            it[KEY_CONTINUE_WATCHING_DISMISSED_AT_MS] = timestampMs.coerceAtLeast(0L)
        }
    }

    suspend fun setDefaultPlaybackSpeed(speed: Float) {
        dataStore.edit {
            it[KEY_DEFAULT_SPEED] = speed.coerceIn(0.5f, 3.0f)
        }
    }

    suspend fun setWifiOnlyDownloads(wifiOnly: Boolean) {
        dataStore.edit { it[KEY_WIFI_ONLY] = wifiOnly }
    }

    suspend fun setExportFolderMode(mode: ExportFolderMode) {
        dataStore.edit { it[KEY_EXPORT_FOLDER_MODE] = mode.name }
    }

    suspend fun setCaptionsDefault(enabled: Boolean) {
        dataStore.edit { it[KEY_CAPTIONS_DEFAULT] = enabled }
    }

    suspend fun setHideSpeakerNames(enabled: Boolean) {
        dataStore.edit { it[KEY_HIDE_SPEAKER_NAMES] = enabled }
    }

    suspend fun setDefaultAudioBoostPercent(percent: Int) {
        dataStore.edit {
            it[KEY_AUDIO_BOOST] = percent.coerceIn(100, 300)
        }
    }

    suspend fun setAnnouncementNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_ANNOUNCEMENT_NOTIFS_ENABLED] = enabled }
    }

    suspend fun setAnnouncementCheckIntervalMinutes(minutes: Long) {
        dataStore.edit {
            it[KEY_ANNOUNCEMENT_INTERVAL_MIN] =
                com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.clampIntervalMinutes(minutes)
        }
    }

    suspend fun saveSelectedCourses(ids: Set<Long>) {
        dataStore.edit {
            it[KEY_SELECTED_COURSES] = ids.map(Long::toString).toSet()
            it[KEY_ANNOUNCEMENT_SCOPE] = AnnouncementNotificationScope.SELECTED.name
        }
    }

    val analysis = dataStore.data.map { AnnouncementAnalysis.decode(it[KEY_ANALYSIS]) }

    suspend fun resetAnalysis() {
        dataStore.edit { it.remove(KEY_ANALYSIS) }
    }

    suspend fun recordCheck(check: AnnouncementCheck, samples: Map<Long, ForumSample> = emptyMap()) {
        dataStore.edit {
            it[KEY_CHECKS] = AnnouncementCheck.append(it[KEY_CHECKS], check)
            if (samples.isNotEmpty()) {
                it[KEY_ANALYSIS] = AnnouncementAnalysis.decode(it[KEY_ANALYSIS]).record(check.time, samples).encode()
            }
        }
    }

    suspend fun clearAnnouncementPreferences() {
        dataStore.edit {
            it.remove(KEY_SELECTED_COURSES)
            it.remove(KEY_CHECKS)
            it.remove(KEY_ANALYSIS)
            if (it[KEY_ANNOUNCEMENT_SCOPE] == AnnouncementNotificationScope.SELECTED.name) {
                it.remove(KEY_ANNOUNCEMENT_SCOPE)
            }
        }
    }

    suspend fun setAnnouncementNotificationScope(scope: AnnouncementNotificationScope) {
        dataStore.edit { it[KEY_ANNOUNCEMENT_SCOPE] = scope.name }
    }

    suspend fun setForumNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_FORUM_NOTIFS_ENABLED] = enabled }
    }

    suspend fun setForumCheckIntervalMinutes(minutes: Long) {
        dataStore.edit {
            it[KEY_FORUM_INTERVAL_MIN] =
                com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.clampIntervalMinutes(minutes)
        }
    }

    suspend fun setGradeNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_GRADE_NOTIFS_ENABLED] = enabled }
    }

    suspend fun setGradeCheckIntervalMinutes(minutes: Long) {
        dataStore.edit {
            it[KEY_GRADE_INTERVAL_MIN] =
                com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules.clampIntervalMinutes(minutes)
        }
    }

    suspend fun setGradeNotificationScope(scope: AnnouncementNotificationScope) {
        dataStore.edit { it[KEY_GRADE_SCOPE] = scope.name }
    }

    suspend fun setQuietHoursEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_QUIET_HOURS_ENABLED] = enabled }
    }

    suspend fun setAssignmentRemindersEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_ASSIGNMENT_REMINDERS_ENABLED] = enabled }
    }

    suspend fun setAssignmentReminderHoursBefore(hours: Int) {
        dataStore.edit { it[KEY_ASSIGNMENT_REMINDER_HOURS] = hours.coerceIn(3, 72) }
    }

    /**
     * Effective BGU campus for Historical Grade Distribution Search:
     * 1. Explicit user selection (remembered across sessions)
     * 2. Auto-detected BGU4U campus (from transcript / Page 22)
     * 3. Default Beer-Sheva (`0`)
     */
    val activeHistoricalCampusFlow: Flow<BguCampus> = dataStore.data.map { prefs ->
        BguCampus.fromStoredSlug(prefs[KEY_HISTORICAL_SELECTED_CAMPUS])
            ?: BguCampus.fromStoredSlug(prefs[KEY_BGU4U_DETECTED_CAMPUS])
            ?: BguCampus.BEER_SHEVA
    }

    val detectedBgu4uCampusFlow: Flow<BguCampus?> = dataStore.data.map { prefs ->
        BguCampus.fromStoredSlug(prefs[KEY_BGU4U_DETECTED_CAMPUS])
    }

    suspend fun setSelectedHistoricalCampus(campus: BguCampus?) {
        dataStore.edit { prefs ->
            if (campus == null) {
                prefs.remove(KEY_HISTORICAL_SELECTED_CAMPUS)
            } else {
                prefs[KEY_HISTORICAL_SELECTED_CAMPUS] = campus.slug
            }
        }
    }

    suspend fun setDetectedBgu4uCampus(campus: BguCampus) {
        dataStore.edit { it[KEY_BGU4U_DETECTED_CAMPUS] = campus.slug }
    }

    suspend fun currentDetectedBgu4uCampus(): BguCampus? = detectedBgu4uCampusFlow.first()

    /**
     * Strictly per-campus recent search history (Beer-Sheva and Eilat are never mixed).
     */
    fun observeHistoricalRecents(campus: BguCampus): Flow<List<String>> {
        val key = recentsKeyFor(campus)
        return dataStore.data.map { prefs ->
            decodeRecentsList(prefs[key])
        }
    }

    suspend fun recordHistoricalRecent(campus: BguCampus, courseCode: String) {
        val clean = courseCode.trim()
        if (clean.isEmpty()) return
        val key = recentsKeyFor(campus)
        dataStore.edit { prefs ->
            val current = decodeRecentsList(prefs[key])
            val updated = (listOf(clean) + current.filterNot { it == clean }).take(MAX_HISTORICAL_RECENTS)
            prefs[key] = updated.joinToString(",")
        }
    }

    suspend fun clearHistoricalRecents(campus: BguCampus) {
        val key = recentsKeyFor(campus)
        dataStore.edit { it.remove(key) }
    }

    suspend fun readCatalogRemoteMeta(campus: BguCampus): Pair<String?, Long> {
        val prefs = dataStore.data.first()
        val etag = prefs[catalogEtagKeyFor(campus)]?.takeIf { it.isNotBlank() }
        val checkedAt = prefs[catalogCheckedAtKeyFor(campus)] ?: 0L
        return etag to checkedAt
    }

    suspend fun saveCatalogRemoteMeta(campus: BguCampus, etag: String?, checkedAtMs: Long) {
        dataStore.edit { prefs ->
            if (!etag.isNullOrBlank()) {
                prefs[catalogEtagKeyFor(campus)] = etag
            }
            prefs[catalogCheckedAtKeyFor(campus)] = checkedAtMs
        }
    }

    suspend fun clearBgu4uUserPreferences() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_HISTORICAL_SELECTED_CAMPUS)
            prefs.remove(KEY_BGU4U_DETECTED_CAMPUS)
            prefs.remove(KEY_HISTORICAL_RECENTS_BS)
            prefs.remove(KEY_HISTORICAL_RECENTS_EILAT)
        }
    }

    private fun recentsKeyFor(campus: BguCampus): Preferences.Key<String> = when (campus) {
        BguCampus.BEER_SHEVA -> KEY_HISTORICAL_RECENTS_BS
        BguCampus.EILAT -> KEY_HISTORICAL_RECENTS_EILAT
    }

    private fun catalogEtagKeyFor(campus: BguCampus): Preferences.Key<String> = when (campus) {
        BguCampus.BEER_SHEVA -> KEY_CATALOG_ETAG_BS
        BguCampus.EILAT -> KEY_CATALOG_ETAG_EILAT
    }

    private fun catalogCheckedAtKeyFor(campus: BguCampus): Preferences.Key<Long> = when (campus) {
        BguCampus.BEER_SHEVA -> KEY_CATALOG_CHECKED_AT_BS
        BguCampus.EILAT -> KEY_CATALOG_CHECKED_AT_EILAT
    }

    private fun decodeRecentsList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_HISTORICAL_RECENTS)
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_AMOLED_DARK = booleanPreferencesKey("amoled_dark")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val KEY_ACCENT_COLOR = stringPreferencesKey("accent_color")
        private val KEY_ACADEMIC_YEAR_FORMAT = stringPreferencesKey("academic_year_format")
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
        private val KEY_HISTORICAL_SELECTED_CAMPUS = stringPreferencesKey("historical_dist_selected_campus")
        private val KEY_BGU4U_DETECTED_CAMPUS = stringPreferencesKey("bgu4u_detected_campus")
        private val KEY_HISTORICAL_RECENTS_BS = stringPreferencesKey("historical_dist_recents_bs")
        private val KEY_HISTORICAL_RECENTS_EILAT = stringPreferencesKey("historical_dist_recents_eilat")
        private val KEY_CATALOG_ETAG_BS = stringPreferencesKey("bgu_catalog_etag_bs")
        private val KEY_CATALOG_ETAG_EILAT = stringPreferencesKey("bgu_catalog_etag_eilat")
        private val KEY_CATALOG_CHECKED_AT_BS = longPreferencesKey("bgu_catalog_checked_at_bs")
        private val KEY_CATALOG_CHECKED_AT_EILAT = longPreferencesKey("bgu_catalog_checked_at_eilat")
        private const val MAX_HISTORICAL_RECENTS = 8
    }
}
