package com.betterbgu.app.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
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

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val amoledDark: Boolean = false,
    val dynamicColor: Boolean = false,
    val defaultCourseFilter: CourseClassification = CourseClassification.FAVOURITES,
    val defaultPlaybackSpeed: Float = 1.0f,
    val wifiOnlyDownloads: Boolean = true,
    val captionsDefault: Boolean = true,
    val defaultAudioBoostPercent: Int = 100,
)

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "better_bgu_settings",
)

class SettingsRepository(
    private val context: Context,
) {
    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            themeMode = prefs[KEY_THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            amoledDark = prefs[KEY_AMOLED_DARK] ?: false,
            dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: false,
            defaultCourseFilter = prefs[KEY_DEFAULT_COURSE_FILTER]
                ?.let { runCatching { CourseClassification.valueOf(it) }.getOrNull() }
                ?: CourseClassification.FAVOURITES,
            defaultPlaybackSpeed = (prefs[KEY_DEFAULT_SPEED] ?: 1.0f).coerceIn(0.5f, 3.0f),
            wifiOnlyDownloads = prefs[KEY_WIFI_ONLY] ?: true,
            captionsDefault = prefs[KEY_CAPTIONS_DEFAULT] ?: true,
            defaultAudioBoostPercent = (prefs[KEY_AUDIO_BOOST] ?: 100).coerceIn(100, 300),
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

    suspend fun setDefaultCourseFilter(filter: CourseClassification) {
        context.settingsDataStore.edit { it[KEY_DEFAULT_COURSE_FILTER] = filter.name }
    }

    suspend fun setDefaultPlaybackSpeed(speed: Float) {
        context.settingsDataStore.edit {
            it[KEY_DEFAULT_SPEED] = speed.coerceIn(0.5f, 3.0f)
        }
    }

    suspend fun setWifiOnlyDownloads(wifiOnly: Boolean) {
        context.settingsDataStore.edit { it[KEY_WIFI_ONLY] = wifiOnly }
    }

    suspend fun setCaptionsDefault(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_CAPTIONS_DEFAULT] = enabled }
    }

    suspend fun setDefaultAudioBoostPercent(percent: Int) {
        context.settingsDataStore.edit {
            it[KEY_AUDIO_BOOST] = percent.coerceIn(100, 300)
        }
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_AMOLED_DARK = booleanPreferencesKey("amoled_dark")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val KEY_DEFAULT_COURSE_FILTER = stringPreferencesKey("default_course_filter")
        private val KEY_DEFAULT_SPEED = floatPreferencesKey("default_playback_speed")
        private val KEY_WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
        private val KEY_CAPTIONS_DEFAULT = booleanPreferencesKey("captions_default")
        private val KEY_AUDIO_BOOST = intPreferencesKey("default_audio_boost_percent")
    }
}
