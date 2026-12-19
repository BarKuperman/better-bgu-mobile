package com.betterbgu.app.feature.overview

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

data class CalendarDayCell(
    val date: LocalDate,
    val dayOfWeekShort: String,
    val dayOfMonth: Int,
    val isToday: Boolean,
    val isSelected: Boolean,
    val openCount: Int,
    val hasUrgent: Boolean,
    val completedCount: Int,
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
 * Pure-JVM calendar grouping, week strip, midnight refresh, and selection reconciliation rules
 * for the Deadlines screen. All date boundaries are evaluated in Israel time (`Asia/Jerusalem`).
 */
object DeadlineCalendarRules {

    val ISRAEL_ZONE: ZoneId = ZoneId.of("Asia/Jerusalem")

    private val dayOfWeekFormatter = DateTimeFormatter.ofPattern("EEE", Locale.US)
    private val sameYearDayFormatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
    private val crossYearDayFormatter = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US)
    private val monthOnlyFormatter = DateTimeFormatter.ofPattern("MMM", Locale.US)
    private val monthYearFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

    fun todayFor(nowMs: Long, zoneId: ZoneId = ISRAEL_ZONE): LocalDate =
        Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()

    fun localDateFor(epochMs: Long, zoneId: ZoneId = ISRAEL_ZONE): LocalDate? {
        if (epochMs <= 0L) return null
        return Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate()
    }

    /**
     * BGU academic weeks run Sunday through Saturday.
     */
    fun weekStartFor(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))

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
        val openByDate = openItems
            .mapNotNull { item -> localDateFor(item.effectiveDueMs, zoneId)?.let { it to item } }
            .groupBy({ it.first }, { it.second })
        val completedByDate = completedItems
            .mapNotNull { item -> localDateFor(item.effectiveDueMs, zoneId)?.let { it to item } }
            .groupBy({ it.first }, { it.second })

        return (0L..6L).map { offset ->
            val date = weekStart.plusDays(offset)
            val dayOpen = openByDate[date].orEmpty()
            val dayCompleted = completedByDate[date].orEmpty()
            CalendarDayCell(
                date = date,
                dayOfWeekShort = date.format(dayOfWeekFormatter),
                dayOfMonth = date.dayOfMonth,
                isToday = date == today,
                isSelected = date == selectedDate,
                openCount = dayOpen.size,
                hasUrgent = dayOpen.any { it.stableKey in urgentKeys },
                completedCount = dayCompleted.size,
            )
        }
    }

    fun groupAgenda(
        overdue: List<DeadlineItemUi>,
        dueSoon: List<DeadlineItemUi>,
        upcoming: List<DeadlineItemUi>,
        completed: List<DeadlineItemUi>,
        today: LocalDate,
        selectedDate: LocalDate?,
        zoneId: ZoneId = ISRAEL_ZONE,
    ): DeadlineAgendaSections {
        val deterministicTimeOrder = compareBy<DeadlineItemUi> { it.effectiveDueMs }
            .thenBy { it.stableKey }

        if (selectedDate != null) {
            val allOpen = overdue + dueSoon + upcoming
            val dayOpen = allOpen
                .filter { localDateFor(it.effectiveDueMs, zoneId) == selectedDate }
                .sortedWith(deterministicTimeOrder)
            val dayCompleted = completed
                .filter { localDateFor(it.effectiveDueMs, zoneId) == selectedDate }
                .sortedWith(deterministicTimeOrder)
            return DeadlineAgendaSections(
                selectedDayOpen = dayOpen,
                selectedDayCompleted = dayCompleted,
            )
        }

        val openNonOverdue = dueSoon + upcoming
        val (dated, undated) = openNonOverdue.partition { it.effectiveDueMs > 0L }

        val groupedDays = dated
            .groupBy { requireNotNull(localDateFor(it.effectiveDueMs, zoneId)) }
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
     * Computes milliseconds until 00:00:01 on the next calendar day in [zoneId].
     */
    fun nextMidnightDelayMs(nowMs: Long, zoneId: ZoneId = ISRAEL_ZONE): Long {
        val nowZoned = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val nextMidnight = nowZoned.toLocalDate().plusDays(1).atStartOfDay(zoneId).plusSeconds(1)
        return (nextMidnight.toInstant().toEpochMilli() - nowMs).coerceAtLeast(1_000L)
    }
}
