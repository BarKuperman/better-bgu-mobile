package com.betterbgu.app.feature.syllabus

import com.betterbgu.app.core.database.CourseSyllabusEntity
import com.betterbgu.app.core.network.ParsedCourseSyllabus
import com.betterbgu.app.core.network.SyllabusEvaluationItem
import com.betterbgu.app.core.network.SyllabusLanguageState
import com.betterbgu.app.core.network.SyllabusSectionBlock
import com.betterbgu.app.core.network.SyllabusStaffGroupOption
import com.betterbgu.app.core.network.SyllabusStaffSession
import com.betterbgu.app.core.network.SyllabusStatus

data class EvaluationBarSegment(
    val itemIndex: Int,
    val label: String,
    val weightPercent: Double,
    val fraction: Float,
)

data class SyllabusSectionAnchor(
    val blockIndex: Int,
    val type: String,
    val label: String,
)

data class ConsolidatedStaffSession(
    val session: SyllabusStaffSession,
    val mainGroupIds: List<String>,
)

/**
 * Pure JVM rules for Course Syllabus filtering, chart normalization, caching policy,
 * and Course Hub summary formatting. Zero Android dependencies.
 */
object SyllabusRules {
    const val ALL_GROUPS_VALUE = "all_groups"

    /**
     * Syllabus updates are manual-refresh-only once synced. Only auto-fetch on the very first
     * visit when no syllabus row has ever been synced for this course.
     */
    fun shouldAutoLoadInitial(
        entity: CourseSyllabusEntity?,
        hasAttemptedInitialLoad: Boolean,
    ): Boolean {
        if (hasAttemptedInitialLoad) return false
        return entity == null || entity.lastSyncedAt <= 0L
    }

    fun formatCourseHubSubtitle(entity: CourseSyllabusEntity?): String {
        if (entity == null || entity.lastSyncedAt <= 0L) return "Tap to load"
        if (entity.status == SyllabusStatus.NOT_AVAILABLE) return "Not published"
        val credits = entity.creditsText.trim()
        val sections = entity.sectionsCount
        return when {
            credits.isNotBlank() && sections > 0 ->
                "$credits credits · $sections section${if (sections == 1) "" else "s"}"
            credits.isNotBlank() -> "$credits credits"
            sections > 0 -> "$sections section${if (sections == 1) "" else "s"}"
            else -> "Available"
        }
    }

    fun resolveActivePayload(
        entity: CourseSyllabusEntity?,
        decode: (String?) -> ParsedCourseSyllabus?,
    ): ParsedCourseSyllabus? {
        if (entity == null || entity.status != SyllabusStatus.AVAILABLE) return null
        val primaryRaw = when (entity.activeLanguageState) {
            SyllabusLanguageState.HEBREW -> entity.hebrewPayloadJson
            SyllabusLanguageState.ENGLISH -> entity.englishPayloadJson
            else -> entity.hebrewPayloadJson ?: entity.englishPayloadJson
        }
        val fallbackRaw = when (entity.activeLanguageState) {
            SyllabusLanguageState.HEBREW -> entity.englishPayloadJson
            SyllabusLanguageState.ENGLISH -> entity.hebrewPayloadJson
            else -> null
        }
        return decode(primaryRaw) ?: decode(fallbackRaw)
    }

    fun resolveStaffGroupOptions(
        rawOptions: List<SyllabusStaffGroupOption>,
        sessions: List<SyllabusStaffSession>,
    ): List<SyllabusStaffGroupOption> {
        val nonAllOptions = rawOptions.filter { it.value != ALL_GROUPS_VALUE }
        if (nonAllOptions.size >= 2) {
            val hasAll = rawOptions.any { it.value == ALL_GROUPS_VALUE }
            return if (hasAll) {
                rawOptions
            } else {
                listOf(SyllabusStaffGroupOption(ALL_GROUPS_VALUE, "All groups")) + nonAllOptions
            }
        }
        val derivedGroups = sessions.mapNotNull { it.mainGroupId.takeIf(String::isNotBlank) }.distinct()
        if (derivedGroups.size < 2) return emptyList()
        return listOf(SyllabusStaffGroupOption(ALL_GROUPS_VALUE, "All groups")) +
            derivedGroups.map { g -> SyllabusStaffGroupOption(g, "Group $g") }
    }

    fun shouldShowGroupFilter(
        rawOptions: List<SyllabusStaffGroupOption>,
        sessions: List<SyllabusStaffSession>,
    ): Boolean = resolveStaffGroupOptions(rawOptions, sessions).size >= 3

    fun filterStaffSessions(
        sessions: List<SyllabusStaffSession>,
        selectedGroupValue: String,
    ): List<SyllabusStaffSession> {
        if (selectedGroupValue.isBlank() || selectedGroupValue == ALL_GROUPS_VALUE) return sessions
        return sessions.filter { s ->
            s.mainGroupId == selectedGroupValue || s.groupId == selectedGroupValue
        }
    }

    /**
     * Consolidates staff session rows that have identical visible details (role, name, email,
     * office hours, instruction mode, date range, location, schedule) into a single card,
     * preserving original encounter order and collecting distinct group IDs.
     */
    fun consolidateStaffSessions(
        sessions: List<SyllabusStaffSession>,
    ): List<ConsolidatedStaffSession> {
        data class DetailsKey(
            val roleType: String,
            val name: String,
            val email: String,
            val officeHours: String,
            val instructionMode: String,
            val dateRange: String,
            val location: String,
            val schedule: String,
        )

        fun norm(s: String?): String = s?.trim()?.replace(Regex("\\s+"), " ").orEmpty()

        val grouped = LinkedHashMap<DetailsKey, Pair<SyllabusStaffSession, LinkedHashSet<String>>>()
        for (session in sessions) {
            val key = DetailsKey(
                roleType = norm(session.roleType),
                name = norm(session.name),
                email = norm(session.email).lowercase(),
                officeHours = norm(session.officeHours),
                instructionMode = norm(session.instructionMode),
                dateRange = norm(session.dateRange),
                location = norm(session.location),
                schedule = norm(session.schedule),
            )
            val entry = grouped.getOrPut(key) { session to LinkedHashSet() }
            session.mainGroupId.trim().takeIf { it.isNotBlank() }?.let { entry.second.add(it) }
        }
        return grouped.values.map { (firstSession, groupIds) ->
            ConsolidatedStaffSession(
                session = firstSession,
                mainGroupIds = groupIds.toList(),
            )
        }
    }

    fun computeEvaluationSegments(
        items: List<SyllabusEvaluationItem>,
    ): List<EvaluationBarSegment> {
        val weighted = items.mapIndexedNotNull { idx, item ->
            val pct = item.weightPercent?.takeIf { it > 0.0 } ?: return@mapIndexedNotNull null
            Triple(idx, item.name, pct)
        }
        val sum = weighted.sumOf { it.third }
        if (sum <= 0.0) return emptyList()
        return weighted.map { (idx, name, pct) ->
            EvaluationBarSegment(
                itemIndex = idx,
                label = name,
                weightPercent = pct,
                fraction = (pct / sum).toFloat().coerceIn(0.01f, 1f),
            )
        }
    }

    fun buildSectionAnchors(blocks: List<SyllabusSectionBlock>): List<SyllabusSectionAnchor> {
        return blocks.mapIndexed { idx, block ->
            val label = block.title.trim().ifBlank {
                when (block.type) {
                    "course_info" -> "Details"
                    "course_staff" -> "Staff"
                    "description" -> "Description"
                    "learn_outcome" -> "Outcomes"
                    "manner_sessment" -> "Evaluation"
                    "requirements" -> "Requirements"
                    "study_subject" -> "Outline"
                    "bibliography" -> "Bibliography"
                    else -> "Section ${idx + 1}"
                }
            }
            SyllabusSectionAnchor(
                blockIndex = idx,
                type = block.type,
                label = label,
            )
        }
    }

    fun formatLanguageShortLabel(state: Int, rawLabel: String): String = when (state) {
        SyllabusLanguageState.HEBREW -> "עברית"
        SyllabusLanguageState.ENGLISH -> "EN"
        else -> rawLabel.ifBlank { "?" }
    }
}
