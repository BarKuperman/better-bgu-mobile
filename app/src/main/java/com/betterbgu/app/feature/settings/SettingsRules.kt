package com.betterbgu.app.feature.settings

import com.betterbgu.app.core.bgu4u.BguCampus
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules
import com.betterbgu.app.core.settings.AcademicYearFormat
import com.betterbgu.app.core.settings.AppSettings
import com.betterbgu.app.core.settings.ThemeMode
import com.betterbgu.app.core.storage.formatStorageBytes
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import java.util.Locale

/**
 * Top-level Settings categories used by both the Compact/Medium hub drill-in flow
 * and the Expanded tablet 2-pane Master–Detail layout.
 */
enum class SettingsCategory(
    val title: String,
) {
    APPEARANCE("Appearance"),
    NOTIFICATIONS("Notifications & Alerts"),
    STUDY("Courses & Playback"),
    STORAGE("Storage & Diagnostics"),
    ACCOUNT("Account & Security"),
}

enum class SettingsBackAction {
    RETURN_TO_HUB,
    EXIT_SETTINGS,
}

data class StorageBarFractions(
    val videoFraction: Float,
    val fileFraction: Float,
    val cacheFraction: Float,
    val hasAnyData: Boolean,
)

/**
 * Pure-JVM formatting, summary, and adaptive layout rules for [SettingsScreen].
 * Zero Android dependencies so every rule is fast and unit-testable.
 */
object SettingsRules {

    val PRIMARY_CATEGORIES: List<SettingsCategory> = listOf(
        SettingsCategory.APPEARANCE,
        SettingsCategory.NOTIFICATIONS,
        SettingsCategory.STUDY,
        SettingsCategory.STORAGE,
    )

    val PLAYBACK_SPEED_PRESETS: List<Float> = listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

    fun supportsTwoPane(windowWidthDp: Int): Boolean {
        return AdaptiveLayoutRules.supportsTwoPane(windowWidthDp) &&
            AdaptiveLayoutRules.canFitTwoPanes(windowWidthDp)
    }

    fun masterPaneWidthDp(windowWidthDp: Int): Int {
        val maxForDetail = (windowWidthDp - AdaptiveLayoutRules.PANE_DIVIDER_WIDTH_DP - AdaptiveLayoutRules.MIN_PANE_WIDTH_DP)
            .coerceAtLeast(AdaptiveLayoutRules.MIN_PANE_WIDTH_DP)
        val upper = minOf(360, maxForDetail)
        val lower = minOf(320, upper)
        return (windowWidthDp * 0.34f).toInt().coerceIn(lower, upper)
    }

    fun resolveBackAction(
        useTwoPane: Boolean,
        isViewingPhoneDetail: Boolean,
    ): SettingsBackAction {
        return if (!useTwoPane && isViewingPhoneDetail) {
            SettingsBackAction.RETURN_TO_HUB
        } else {
            SettingsBackAction.EXIT_SETTINGS
        }
    }

    fun activeAlertsCount(settings: AppSettings): Int {
        var count = 0
        if (settings.announcementNotificationsEnabled) count++
        if (settings.forumNotificationsEnabled) count++
        if (settings.gradeNotificationsEnabled) count++
        if (settings.assignmentRemindersEnabled) count++
        return count
    }

    fun formatPlaybackSpeed(speed: Float): String {
        val rounded = (speed * 100f).toInt() / 100f
        return when {
            rounded % 1f == 0f -> String.format(Locale.US, "%.0f×", rounded)
            (rounded * 10f) % 1f == 0f -> String.format(Locale.US, "%.1f×", rounded)
            else -> String.format(Locale.US, "%.2f×", rounded)
        }
    }

    fun deriveMonogram(username: String?): String {
        val cleaned = username?.trim().orEmpty()
        if (cleaned.isEmpty()) return "BG"
        val parts = cleaned.split(Regex("""[._\-\s@]+""")).filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
            cleaned.length >= 2 -> cleaned.take(2).uppercase(Locale.US)
            else -> cleaned.uppercase(Locale.US)
        }
    }

    fun categorySummary(
        category: SettingsCategory,
        settings: AppSettings,
        username: String?,
        hasGezerId: Boolean,
        totalOfflineBytes: Long,
        totalCacheBytes: Long,
        supportsDynamicColor: Boolean,
    ): String = when (category) {
        SettingsCategory.APPEARANCE -> {
            val modeLabel = when (settings.themeMode) {
                ThemeMode.SYSTEM -> "System"
                ThemeMode.LIGHT -> "Light"
                ThemeMode.DARK -> "Dark"
            }
            val colorLabel = if (settings.dynamicColor && supportsDynamicColor) {
                "Material You"
            } else {
                settings.accentColor.displayName
            }
            buildList {
                add(modeLabel)
                add(colorLabel)
                if (settings.amoledDark) add("AMOLED")
                if (settings.academicYearFormat == AcademicYearFormat.GREGORIAN) add("2025")
            }.joinToString(" · ")
        }

        SettingsCategory.NOTIFICATIONS -> {
            val active = activeAlertsCount(settings)
            val base = when {
                active == 0 -> "All paused"
                settings.announcementNotificationsEnabled &&
                    settings.announcementNotificationScope == com.betterbgu.app.core.settings.AnnouncementNotificationScope.SELECTED ->
                    "$active active · ${settings.selectedAnnouncementCourses.orEmpty().size} selected courses"
                else -> "$active active"
            }
            if (settings.quietHoursEnabled) "$base · Quiet 00:00–06:00" else base
        }

        SettingsCategory.STUDY -> {
            val filterLabel = when (settings.defaultCourseFilter) {
                CourseClassification.FAVOURITES -> "Starred"
                CourseClassification.IN_PROGRESS -> "In Progress"
                CourseClassification.ALL -> "All courses"
                else -> "Starred"
            }
            val captionsLabel = if (settings.captionsDefault) "Captions on" else "Captions off"
            val namesLabel = if (settings.hideSpeakerNames) "Names hidden" else "Names shown"
            "$filterLabel · ${formatPlaybackSpeed(settings.defaultPlaybackSpeed)} · $captionsLabel · $namesLabel"
        }

        SettingsCategory.STORAGE -> {
            val grandTotal = (totalOfflineBytes + totalCacheBytes).coerceAtLeast(0L)
            val sizePart = if (grandTotal > 0L) {
                "${formatStorageBytes(grandTotal)} used"
            } else {
                "No offline downloads"
            }
            val netPart = if (settings.wifiOnlyDownloads) "Wi-Fi only" else "Any network"
            "$sizePart · $netPart · App updates"
        }

        SettingsCategory.ACCOUNT -> {
            val userPart = username?.takeIf { it.isNotBlank() } ?: "Signed in"
            val idPart = if (hasGezerId) "ID connected" else "ID not set"
            val campusPart = when (settings.effectiveBguCampus) {
                BguCampus.EILAT -> "Eilat"
                BguCampus.BEER_SHEVA -> "Beer-Sheva"
            }
            "$userPart · $idPart · $campusPart"
        }
    }

    fun formatIntervalSummary(enabled: Boolean, minutes: Long, scopeLabel: String? = null): String {
        if (!enabled) return "Paused"
        val interval = BackgroundSyncScheduleRules.formatIntervalLabel(minutes)
        return if (scopeLabel.isNullOrBlank()) {
            "Every $interval"
        } else {
            "Every $interval · $scopeLabel"
        }
    }

    fun computeStorageBarFractions(
        videoBytes: Long,
        fileBytes: Long,
        cacheBytes: Long,
    ): StorageBarFractions {
        val safeVideo = videoBytes.coerceAtLeast(0L)
        val safeFile = fileBytes.coerceAtLeast(0L)
        val safeCache = cacheBytes.coerceAtLeast(0L)
        val total = safeVideo + safeFile + safeCache
        if (total <= 0L) {
            return StorageBarFractions(0f, 0f, 0f, hasAnyData = false)
        }
        return StorageBarFractions(
            videoFraction = safeVideo.toFloat() / total.toFloat(),
            fileFraction = safeFile.toFloat() / total.toFloat(),
            cacheFraction = safeCache.toFloat() / total.toFloat(),
            hasAnyData = true,
        )
    }
}
