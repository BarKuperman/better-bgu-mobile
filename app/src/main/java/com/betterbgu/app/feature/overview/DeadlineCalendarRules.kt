package com.betterbgu.app.feature.overview

import com.betterbgu.app.core.exams.GezerExamRules
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class CalendarViewMode {
    MONTH,
    WEEK,
}

enum class CalendarExamMoedKind {
    MOED_A,
    MOED_B_OR_SPECIAL,
    MIDTERM,
}

data class CalendarExamMarker(
    val courseAccentColorHex: String?,
    val courseId: Long?,
    val isDashed: Boolean,
)

data class CalendarDayCell(
    val date: LocalDate,
    val dayOfWeekShort: String,
    val dayOfMonth: Int,
    val isToday: Boolean,
    val isSelected: Boolean,
    val isInCurrentMonth: Boolean = true,
    val openCount: Int,
    val hasUrgent: Boolean,
    val completedCount: Int,
    val examMarkers: List<CalendarExamMarker> = emptyList(),
)

data class DeadlineDayGroup(
    val date: LocalDate,
    val label: String,
    val items: List<DeadlineItemUi>,
)

data class DeadlineAgendaSections(
    val overdue: List<DeadlineItemUi> = emptyList(),
    val datedDayGroups: List<DeadlineDayGroup> = emptyList(),
    val noDueDate: List<DeadlineItemUi> = emptyList(),
    val selectedDayOpen: List<DeadlineItemUi> = emptyList(),
    val selectedDayCompleted: List<DeadlineItemUi> = emptyList(),
)

/**
 * Pure-JVM calendar grouping, Month/Week grid generation, exam spacing, midnight refresh,
 * and tablet selection reconciliation rules for the unified Calendar screen.
 * All date boundaries are evaluated in Israel time (`Asia/Jerusalem`).
 */
object DeadlineCalendarRules {

    val ISRAEL_ZONE: ZoneId = ZoneId.of("Asia/Jerusalem")

    private val dayOfWeekFormatter = DateTimeFormatter.ofPattern("EEE", Locale.US)
    private val sameYearDayFormatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
    private val crossYearDayFormatter = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US)
    private val monthOnlyFormatter = DateTimeFormatter.ofPattern("MMM", Locale.US)
    private val monthYearFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)
    private val fullMonthYearFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

    fun todayFor(nowMs: Long, zoneId: ZoneId = ISRAEL_ZONE): LocalDate =
        Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()

    fun localDateFor(epochMs: Long, zoneId: ZoneId = ISRAEL_ZONE): LocalDate? {
        if (epochMs <= 0L) return null
        return Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate()
    }

    fun itemDateFor(item: DeadlineItemUi, zoneId: ZoneId = ISRAEL_ZONE): LocalDate? = when (item) {
        is DeadlineItemUi.ExamItem -> item.row.examDate
        else -> localDateFor(item.effectiveDueMs, zoneId)
    }

    fun classifyExamMoedKind(moed: String): CalendarExamMoedKind {
        val normalized = GezerExamRules.normalizeMoedLabel(moed)
        return when {
            GezerExamRules.isMidtermMoed(normalized) -> CalendarExamMoedKind.MIDTERM
            normalized == "א'" || normalized == "מועד א'" || normalized.isEmpty() -> CalendarExamMoedKind.MOED_A
            normalized == "ב'" || normalized == "מועד ב'" ||
                normalized == "מיוחד" || normalized == "מועד מיוחד" ||
                normalized == "ג'" || normalized == "מועד ג'" ||
                normalized == "ד'" || normalized == "מועד ד'" -> CalendarExamMoedKind.MOED_B_OR_SPECIAL
            else -> CalendarExamMoedKind.MOED_A
        }
    }

    /**
     * Converts an exam's calendar date and optional `HH:mm` start time into an epoch millisecond
     * sort key in [zoneId]. Timed exams sort at their actual start time; date-only exams sort
     * at 08:00 local time so they appear cleanly before late-evening assignment deadlines.
     */
    fun examSortEpochMs(
        examDate: LocalDate,
        startTimeText: String?,
        zoneId: ZoneId = ISRAEL_ZONE,
    ): Long {
        val parsedTime = parseLocalTimeOrNull(startTimeText) ?: LocalTime.of(8, 0)
        return LocalDateTime.of(examDate, parsedTime).atZone(zoneId).toInstant().toEpochMilli()
    }

    private fun parseLocalTimeOrNull(raw: String?): LocalTime? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(':')
        if (parts.size < 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        return runCatching { LocalTime.of(hour, minute) }.getOrNull()
    }

    /**
     * Computes concise spacing labels (`"First exam"`, `"Same day"`, `"+3d gap"`) across
     * chronologically sorted upcoming primary (non-Moed-B) exams.
     */
    fun computePrimaryExamGapLabels(
        upcomingPrimaryExams: List<Pair<String, LocalDate>>,
    ): Map<String, String> {
        if (upcomingPrimaryExams.isEmpty()) return emptyMap()
        val sorted = upcomingPrimaryExams.sortedWith(
            compareBy<Pair<String, LocalDate>> { it.second }.thenBy { it.first },
        )
        val result = HashMap<String, String>(sorted.size)
        var prevDate: LocalDate? = null
        for ((id, date) in sorted) {
            val label = if (prevDate == null) {
                "First exam"
            } else {
                val gapDays = date.toEpochDay() - prevDate.toEpochDay()
                when {
                    gapDays <= 0L -> "Same day"
                    gapDays == 1L -> "+1d gap"
                    else -> "+${gapDays}d gap"
                }
            }
            result[id] = label
            prevDate = date
        }
        return result
    }

    /**
     * BGU academic weeks run Sunday through Saturday.
     */
    fun weekStartFor(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))

    fun formatMonthHeader(yearMonth: YearMonth): String =
        yearMonth.format(fullMonthYearFormatter)

    fun formatWeekHeader(weekStart: LocalDate): String {
        val weekEnd = weekStart.plusDays(6)
        return when {
            weekStart.year != weekEnd.year ->
                "${weekStart.format(monthYearFormatter)} – ${weekEnd.format(monthYearFormatter)}"
            weekStart.month != weekEnd.month ->
                "${weekStart.format(monthOnlyFormatter)} – ${weekEnd.format(monthYearFormatter)}"
            else -> weekStart.format(monthYearFormatter)
        }
    }

    fun formatDayHeader(date: LocalDate, today: LocalDate): String {
        val formatted = if (date.year == today.year) {
            date.format(sameYearDayFormatter)
        } else {
            date.format(crossYearDayFormatter)
        }
        return when (date) {
            today -> "Today · $formatted"
            today.plusDays(1) -> "Tomorrow · $formatted"
            today.minusDays(1) -> "Yesterday · $formatted"
            else -> formatted
        }
    }

    fun buildWeekStrip(
        weekStart: LocalDate,
        today: LocalDate,
        selectedDate: LocalDate?,
        openItems: List<DeadlineItemUi>,
        completedItems: List<DeadlineItemUi>,
        urgentKeys: Set<String>,
        zoneId: ZoneId = ISRAEL_ZONE,
    ): List<CalendarDayCell> {
        val dates = (0L..6L).map { offset -> weekStart.plusDays(offset) }
        return buildCellsForDates(
            dates = dates,
            currentMonth = null,
            today = today,
            selectedDate = selectedDate,
            openItems = openItems,
            completedItems = completedItems,
            urgentKeys = urgentKeys,
            zoneId = zoneId,
        )
    }

    /**
     * Builds a full Sun–Sat month grid (28, 35, or 42 cells) for [yearMonth].
     */
    fun buildMonthGrid(
        yearMonth: YearMonth,
        today: LocalDate,
        selectedDate: LocalDate?,
        openItems: List<DeadlineItemUi>,
        completedItems: List<DeadlineItemUi>,
        urgentKeys: Set<String>,
        zoneId: ZoneId = ISRAEL_ZONE,
    ): List<CalendarDayCell> {
        val firstOfMonth = yearMonth.atDay(1)
        val gridStart = weekStartFor(firstOfMonth)
        val lastOfMonth = yearMonth.atEndOfMonth()
        val gridEnd = lastOfMonth.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
        val totalDays = (gridEnd.toEpochDay() - gridStart.toEpochDay() + 1L).toInt()
        val dates = (0 until totalDays).map { offset -> gridStart.plusDays(offset.toLong()) }
        return buildCellsForDates(
            dates = dates,
            currentMonth = yearMonth,
            today = today,
            selectedDate = selectedDate,
            openItems = openItems,
            completedItems = completedItems,
            urgentKeys = urgentKeys,
            zoneId = zoneId,
        )
    }

    private fun buildCellsForDates(
        dates: List<LocalDate>,
        currentMonth: YearMonth?,
        today: LocalDate,
        selectedDate: LocalDate?,
        openItems: List<DeadlineItemUi>,
        completedItems: List<DeadlineItemUi>,
        urgentKeys: Set<String>,
        zoneId: ZoneId,
    ): List<CalendarDayCell> {
        val openDeadlinesByDate = HashMap<LocalDate, MutableList<DeadlineItemUi>>()
        val examsByDate = HashMap<LocalDate, MutableList<DeadlineItemUi.ExamItem>>()

        for (item in openItems) {
            val date = itemDateFor(item, zoneId) ?: continue
            if (item is DeadlineItemUi.ExamItem) {
                examsByDate.getOrPut(date) { ArrayList() }.add(item)
            } else {
                openDeadlinesByDate.getOrPut(date) { ArrayList() }.add(item)
            }
        }

        val completedDeadlinesByDate = HashMap<LocalDate, MutableList<DeadlineItemUi>>()
        for (item in completedItems) {
            val date = itemDateFor(item, zoneId) ?: continue
            if (item is DeadlineItemUi.ExamItem) {
                examsByDate.getOrPut(date) { ArrayList() }.add(item)
            } else {
                completedDeadlinesByDate.getOrPut(date) { ArrayList() }.add(item)
            }
        }

        return dates.map { date ->
            val dayOpenDeadlines = openDeadlinesByDate[date].orEmpty()
            val dayCompletedDeadlines = completedDeadlinesByDate[date].orEmpty()
            val dayExams = examsByDate[date].orEmpty()
                .sortedWith(
                    compareBy<DeadlineItemUi.ExamItem> {
                        if (it.row.moedKind == CalendarExamMoedKind.MOED_B_OR_SPECIAL) 1 else 0
                    }.thenBy { it.effectiveDueMs }
                        .thenBy { it.stableKey },
                )
            val markers = dayExams.map { ex ->
                CalendarExamMarker(
                    courseAccentColorHex = ex.row.courseAccentColorHex,
                    courseId = ex.row.courseIdForAccent,
                    isDashed = ex.row.moedKind == CalendarExamMoedKind.MOED_B_OR_SPECIAL,
                )
            }
            CalendarDayCell(
                date = date,
                dayOfWeekShort = date.format(dayOfWeekFormatter),
                dayOfMonth = date.dayOfMonth,
                isToday = date == today,
                isSelected = date == selectedDate,
                isInCurrentMonth = currentMonth == null || YearMonth.from(date) == currentMonth,
                openCount = dayOpenDeadlines.size,
                hasUrgent = dayOpenDeadlines.any { it.stableKey in urgentKeys },
                completedCount = dayCompletedDeadlines.size,
                examMarkers = markers,
            )
        }
    }

    /**
     * Finds the earliest upcoming exam on or after [today], used for the "Next exam" quick-jump pill
     * when the viewed month/week has no upcoming exams yet.
     */
    fun findNextUpcomingExamDate(
        openItems: List<DeadlineItemUi>,
        today: LocalDate,
    ): LocalDate? {
        return openItems
            .asSequence()
            .filterIsInstance<DeadlineItemUi.ExamItem>()
            .map { it.row.examDate }
            .filter { !it.isBefore(today) }
            .minOrNull()
    }

    fun groupAgenda(
        overdue: List<DeadlineItemUi>,
        dueSoon: List<DeadlineItemUi>,
        upcoming: List<DeadlineItemUi>,
        completed: List<DeadlineItemUi>,
        today: LocalDate,
        selectedDate: LocalDate?,
        extraDayItems: List<DeadlineItemUi> = emptyList(),
        zoneId: ZoneId = ISRAEL_ZONE,
    ): DeadlineAgendaSections {
        val deterministicTimeOrder = compareBy<DeadlineItemUi> { it.effectiveDueMs }
            .thenBy { it.stableKey }

        if (selectedDate != null) {
            val allOpen = overdue + dueSoon + upcoming
            val dayOpen = allOpen
                .filter { itemDateFor(it, zoneId) == selectedDate }
                .sortedWith(deterministicTimeOrder)
            val completedPool = (completed + extraDayItems).distinctBy { it.stableKey }
            val dayCompleted = completedPool
                .filter { itemDateFor(it, zoneId) == selectedDate }
                .sortedWith(deterministicTimeOrder)
            return DeadlineAgendaSections(
                selectedDayOpen = dayOpen,
                selectedDayCompleted = dayCompleted,
            )
        }

        val openNonOverdue = dueSoon + upcoming
        val (dated, undated) = openNonOverdue.partition { itemDateFor(it, zoneId) != null }

        val groupedDays = dated
            .groupBy { requireNotNull(itemDateFor(it, zoneId)) }
            .toSortedMap()
            .map { (date, items) ->
                DeadlineDayGroup(
                    date = date,
                    label = formatDayHeader(date, today),
                    items = items.sortedWith(deterministicTimeOrder),
                )
            }

        val sortedUndated = undated.sortedBy { it.stableKey }
        val sortedOverdue = overdue.sortedWith(
            compareByDescending<DeadlineItemUi> { it.effectiveDueMs }
                .thenBy { it.stableKey },
        )

        return DeadlineAgendaSections(
            overdue = sortedOverdue,
            datedDayGroups = groupedDays,
            noDueDate = sortedUndated,
        )
    }

    /**
     * Clears a tablet detail pane selection whenever filtering, muting, or collapsing hides it,
     * while preserving any restored selection until initial Room loading completes.
     */
    fun reconcileSelection(
        selectedKey: String?,
        visibleKeys: Set<String>,
        isInitialLoading: Boolean = false,
    ): String? {
        if (selectedKey == null) return null
        if (isInitialLoading) return selectedKey
        return if (selectedKey in visibleKeys) selectedKey else null
    }

    /**
     * Resolves the tablet detail pane selection when the selected calendar day changes.
     * Whenever the user picks a day (`selectedDate != null` and changed), automatically switches
     * the detail pane to the first item of that day (open first, then completed, or `null` if
     * the day is empty). Otherwise falls back to [reconcileSelection].
     */
    fun resolveSelectionForDayChange(
        previousSelectedDate: LocalDate?,
        selectedDate: LocalDate?,
        agenda: DeadlineAgendaSections,
        currentSelectedKey: String?,
        visibleKeys: Set<String>,
        isInitialLoading: Boolean = false,
    ): String? {
        if (isInitialLoading) return currentSelectedKey
        if (selectedDate != null && selectedDate != previousSelectedDate) {
            return agenda.selectedDayOpen.firstOrNull()?.stableKey
                ?: agenda.selectedDayCompleted.firstOrNull()?.stableKey
        }
        return reconcileSelection(
            selectedKey = currentSelectedKey,
            visibleKeys = visibleKeys,
            isInitialLoading = false,
        )
    }

    /**
     * Computes milliseconds until 00:00:01 on the next calendar day in [zoneId].
     */
    fun nextMidnightDelayMs(nowMs: Long, zoneId: ZoneId = ISRAEL_ZONE): Long {
        val nowZoned = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val nextMidnight = nowZoned.toLocalDate().plusDays(1).atStartOfDay(zoneId).plusSeconds(1)
        return (nextMidnight.toInstant().toEpochMilli() - nowMs).coerceAtLeast(1_000L)
    }
}
