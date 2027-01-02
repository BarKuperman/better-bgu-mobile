package com.betterbgu.app.core.exams

import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.MobittiExamEntity
import com.betterbgu.app.core.network.mobitti.MobittiConstants
import java.util.Locale

data class ExamScheduleDetails(
    val startTime: String?,
    val endTime: String?,
    val building: String?,
    val room: String?,
    val campus: String?,
    val roomRaw: String,
    val lastUpdatedText: String,
) {
    val isRoomAssigned: Boolean
        get() = !room.isNullOrBlank() || !building.isNullOrBlank()

    val isExplicitlyUnassigned: Boolean
        get() = !isRoomAssigned && roomRaw.trim() == MobittiConstants.UNASSIGNED_ROOM_MARKER
}

data class MergedUpcomingExam(
    val exam: ExamRecordEntity,
    val scheduleDetails: ExamScheduleDetails?,
    val isMobittiOnly: Boolean,
)

/**
 * Pure-JVM reconciliation and display rules linking Mobitti exam hours & rooms
 * (`mobitti_exams`, which omit BGU's 8-digit `courseNumber`) with Gezer upcoming exams
 * (`exam_records`, which omit time/building/room), and supporting standalone Mobitti upcoming
 * exams before Gezer ID is connected.
 */
object MobittiExamMatchRules {

    private val NON_ALNUM_HEBREW_REGEX = Regex("""[^\p{L}\p{N}\s]""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun mergeUpcomingExams(
        gezerUpcoming: List<ExamRecordEntity>,
        mobittiExams: List<MobittiExamEntity>,
        todayEpochDay: Long = GezerExamRules.todayEpochDay(),
    ): List<MergedUpcomingExam> {
        val upcomingMobitti = mobittiExams.filter { item ->
            val day = item.examDateEpochDay
            day != null && day >= todayEpochDay
        }
        val usedMobittiIds = HashSet<String>()
        val merged = ArrayList<MergedUpcomingExam>(gezerUpcoming.size + upcomingMobitti.size)

        // Group counts by (date, normalizedMoed) to allow safe single-candidate fallback.
        val gezerCountBySlot = gezerUpcoming.groupingBy { exam ->
            slotKey(exam.examDateEpochDay, exam.moed)
        }.eachCount()
        val mobittiBySlot = upcomingMobitti.groupBy { item ->
            slotKey(item.examDateEpochDay, item.term)
        }

        for (gezer in gezerUpcoming) {
            val slot = slotKey(gezer.examDateEpochDay, gezer.moed)
            val candidates = mobittiBySlot[slot].orEmpty().filter { it.id !in usedMobittiIds }
            val matched = findBestMobittiMatch(
                gezer = gezer,
                candidates = candidates,
                gezerSlotCount = gezerCountBySlot[slot] ?: 1,
            )
            if (matched != null) {
                usedMobittiIds += matched.id
            }
            merged += MergedUpcomingExam(
                exam = gezer,
                scheduleDetails = matched?.toScheduleDetails(),
                isMobittiOnly = false,
            )
        }

        // Include standalone Mobitti upcoming exams (for users without Gezer ID yet,
        // or exams Mobitti knows about that aren't in Gezer yet).
        for (mobitti in upcomingMobitti) {
            if (mobitti.id in usedMobittiIds) continue
            merged += MergedUpcomingExam(
                exam = mobitti.toSyntheticExamRecord(),
                scheduleDetails = mobitti.toScheduleDetails(),
                isMobittiOnly = true,
            )
        }

        return merged.sortedWith(
            compareBy<MergedUpcomingExam> { it.exam.examDateEpochDay ?: Long.MAX_VALUE }
                .thenBy { it.scheduleDetails?.startTime ?: "99:99" }
                .thenBy { GezerExamRules.moedSortRank(it.exam.moed) }
                .thenBy { it.exam.courseName.lowercase(Locale.ROOT) },
        )
    }

    fun formatTimeRange(details: ExamScheduleDetails?): String? {
        val start = details?.startTime?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val end = details.endTime?.trim()?.takeIf { it.isNotEmpty() && it != start }
        return if (end != null) "$start–$end" else start
    }

    fun formatLocationDisplay(details: ExamScheduleDetails?): String? {
        if (details == null || !details.isRoomAssigned) return null
        val parts = buildList {
            details.building?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            details.room?.trim()?.takeIf { it.isNotEmpty() && it !in this }?.let(::add)
            details.campus?.trim()?.takeIf { it.isNotEmpty() && it !in this }?.let(::add)
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    fun formatCalendarLocation(details: ExamScheduleDetails?): String {
        if (details == null || !details.isRoomAssigned) return ""
        val parts = buildList {
            details.building?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            details.room?.trim()?.takeIf { it.isNotEmpty() && it !in this }?.let(::add)
            details.campus?.trim()?.takeIf { it.isNotEmpty() && it !in this }?.let(::add)
        }
        return parts.joinToString(", ")
    }

    fun normalizeCourseTitle(raw: String): String {
        return NON_ALNUM_HEBREW_REGEX.replace(raw.lowercase(Locale.ROOT), " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun findBestMobittiMatch(
        gezer: ExamRecordEntity,
        candidates: List<MobittiExamEntity>,
        gezerSlotCount: Int,
    ): MobittiExamEntity? {
        if (candidates.isEmpty()) return null
        val gezerNorm = normalizeCourseTitle(gezer.courseName)

        // 1. Exact normalized title match
        candidates.firstOrNull { normalizeCourseTitle(it.courseName) == gezerNorm && gezerNorm.isNotEmpty() }
            ?.let { return it }

        // 2. Containment or token overlap match
        val gezerTokens = tokenize(gezerNorm)
        var bestCandidate: MobittiExamEntity? = null
        var bestScore = 0.0
        for (candidate in candidates) {
            val candNorm = normalizeCourseTitle(candidate.courseName)
            if (candNorm.isEmpty() || gezerNorm.isEmpty()) continue
            val containsMatch = candNorm.contains(gezerNorm) || gezerNorm.contains(candNorm)
            val candTokens = tokenize(candNorm)
            val intersection = gezerTokens.intersect(candTokens).size
            val union = gezerTokens.union(candTokens).size
            val jaccard = if (union > 0) intersection.toDouble() / union.toDouble() else 0.0
            val score = when {
                containsMatch -> 0.85 + (jaccard * 0.15)
                intersection >= 2 || jaccard >= 0.5 -> jaccard
                else -> 0.0
            }
            if (score > bestScore) {
                bestScore = score
                bestCandidate = candidate
            }
        }
        if (bestCandidate != null && bestScore >= 0.5) {
            return bestCandidate
        }

        // 3. Safe single-candidate fallback: only 1 Gezer exam & 1 Mobitti exam on this date+moed
        if (gezerSlotCount == 1 && candidates.size == 1) {
            return candidates.single()
        }
        return null
    }

    private fun tokenize(normalized: String): Set<String> {
        if (normalized.isBlank()) return emptySet()
        return normalized.split(' ')
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun slotKey(epochDay: Long?, moed: String): String {
        val normalizedMoed = GezerExamRules.normalizeMoedLabel(moed)
        return "${epochDay ?: -1L}|$normalizedMoed"
    }

    private fun MobittiExamEntity.toScheduleDetails(): ExamScheduleDetails = ExamScheduleDetails(
        startTime = startTime,
        endTime = endTime,
        building = building,
        room = room,
        campus = campus,
        roomRaw = roomRaw,
        lastUpdatedText = lastUpdatedText,
    )

    private fun MobittiExamEntity.toSyntheticExamRecord(): ExamRecordEntity = ExamRecordEntity(
        id = id,
        semesterOrder = 0,
        semesterTitle = "",
        courseNumber = "",
        courseName = courseName,
        groupNumber = "",
        examPeriod = "",
        moed = term,
        examDateText = dateText,
        examDateEpochDay = examDateEpochDay,
        notebookStatus = ExamNotebookStatus.UPCOMING,
        notebookStatusText = "",
        scanInputName = null,
        scanInputValue = null,
        examGradeText = null,
        examGradeValue = null,
        finalGradeText = null,
        finalGradeValue = null,
        gradeStatus = ExamGradeStatus.PENDING,
        gradeStatusText = "",
        publishedAtText = lastUpdatedText,
        publishedAtEpochMs = 0L,
        localPdfPath = null,
        rowOrder = 0,
        lastSyncedAt = lastSyncedAt,
    )
}
