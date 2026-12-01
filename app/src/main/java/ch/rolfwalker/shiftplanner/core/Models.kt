package ch.rolfwalker.shiftplanner.core

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/*
 * Data model, port of the SwiftData models in Shared/ (Shift, ShiftType, DayWish, ShiftSwap, TimeEntry, VacationPlan).
 * Immutable data classes; changes go through [Store]. Dates are calendar days "yyyy-MM-dd" like on iOS.
 */

fun newId(): String = UUID.randomUUID().toString().uppercase()

/** Shift type (e.g. F2, S1, N). The image is a file (see [ShiftImages]); [imageVersion] = 0 means no image. */
@Serializable
data class ShiftType(
    val uuid: String = newId(),
    val code: String = "",
    val name: String = "",
    val startTime: String? = "06:30",
    val endTime: String? = "15:00",
    val breakMinutes: Int = 30,
    val allDay: Boolean = false,
    val colorHex: String = "#E8A87C",
    val sceneDescription: String = "",
    val showCodeInImage: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val imageVersion: Long = 0,
) {
    val hasImage: Boolean get() = imageVersion != 0L
    val startMinutes: Int? get() = startTime?.let(TimeMath::minutes)
    val endMinutes: Int? get() = endTime?.let(TimeMath::minutes)

    /** Ends before it starts (e.g. 22:00–06:00): runs over midnight. */
    val isOvernight: Boolean
        get() {
            if (allDay) return false
            val s = startMinutes ?: return false
            val e = endMinutes ?: return false
            return e <= s
        }

    val netHours: Double
        get() {
            if (allDay) return 0.0
            val s = startMinutes ?: return 0.0
            val e = endMinutes ?: return 0.0
            return TimeMath.netHours(s, e, breakMinutes)
        }

    val timeRange: String
        get() = if (allDay || startTime == null || endTime == null) L("ganztags") else "${Fmt.clock(startTime)}–${Fmt.clock(endTime)}"

    /** Minutes in the night window (default 23:00–06:00). */
    fun nightMinutes(nightStart: Int = 23 * 60, nightEnd: Int = 6 * 60): Int {
        if (allDay) return 0
        val s = startMinutes ?: return 0
        val e = endMinutes ?: return 0
        return TimeMath.nightMinutes(s, e, nightStart, nightEnd)
    }

    val kind: ShiftKind
        get() {
            if (allDay) {
                val n = "$code $name".lowercase()
                return if (listOf("ferien", "urlaub", "vacation", "holiday").any { n.contains(it) }) ShiftKind.VACATION else ShiftKind.OFF
            }
            if (nightMinutes() >= 120) return ShiftKind.NIGHT
            return if ((startMinutes ?: 0) < 10 * 60) ShiftKind.EARLY else ShiftKind.LATE
        }

    /** Start and end of the shift on [day] (end on the next day for overnight shifts). */
    fun startOn(day: LocalDate): LocalDateTime? = if (allDay) null else startMinutes?.let { day.atStartOfDay().plusMinutes(it.toLong()) }
    fun endOn(day: LocalDate): LocalDateTime? {
        if (allDay) return null
        val base = endMinutes?.let { day.atStartOfDay().plusMinutes(it.toLong()) } ?: return null
        return if (isOvernight) base.plusDays(1) else base
    }
}

/** Rough classification for statistics and shortcuts. */
enum class ShiftKind {
    EARLY, LATE, NIGHT, OFF, VACATION;

    val isWork: Boolean get() = this != OFF && this != VACATION
}

/** A scheduled shift on a day. There is exactly one per day (the store is keyed by date). */
@Serializable
data class Shift(
    val date: String,
    val typeUuid: String,
    /** CalendarContract event id of the synced calendar entry. */
    val calendarEventId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/** A shift together with its type (what views, notifications, widgets work with). */
data class PlannedShift(val shift: Shift, val type: ShiftType) {
    val date: String get() = shift.date
    val day: LocalDate get() = LocalDate.parse(shift.date)
    val start: LocalDateTime? get() = type.startOn(day)
    val end: LocalDateTime? get() = type.endOn(day)
}

/** Wish for a day: "off" = wunschfrei, "vacation" = Ferien. */
@Serializable
data class DayWish(
    val uuid: String = newId(),
    val date: String = "",
    val kind: String = OFF,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
) {
    val isVacation: Boolean get() = kind == VACATION

    /** granted = off/vacation scheduled, open = nothing scheduled, conflict = a work shift is scheduled. */
    fun status(type: ShiftType?): WishStatus = when {
        type == null -> WishStatus.Open
        type.kind.isWork -> WishStatus.Conflict(type)
        else -> WishStatus.Granted
    }

    companion object {
        const val OFF = "off"
        const val VACATION = "vacation"
    }
}

sealed interface WishStatus {
    data object Granted : WishStatus
    data object Open : WishStatus
    data class Conflict(val type: ShiftType) : WishStatus
}

/** Log of a shift swap with a colleague (who doesn't need the app). */
@Serializable
data class ShiftSwap(
    val uuid: String = newId(),
    val date: String = "",
    val partner: String = "",
    /** Code of the shift I gave away (empty = nothing scheduled that day). */
    val gaveCode: String = "",
    /** Code of the shift I took over (empty = nothing back). */
    val tookCode: String = "",
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/** Actually worked time on a day. Without an entry the planned shift time applies. */
@Serializable
data class TimeEntry(
    val uuid: String = newId(),
    val date: String = "",
    val startMinutes: Int = 0,
    val endMinutes: Int = 0,
    val breakMinutes: Int = 0,
    val note: String = "",
    /** Simply confirmed "as planned". */
    val confirmedAsPlanned: Boolean = false,
    /** Own correction in minutes: plus for extra time, minus for deductions. */
    val adjustMinutes: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
) {
    /** Net working time including the own correction (never negative). */
    val netHours: Double get() = maxOf(0.0, TimeMath.netHours(startMinutes, endMinutes, breakMinutes) + adjustMinutes / 60.0)
    val isOvernight: Boolean get() = endMinutes <= startMinutes
    val timeRange: String get() = "${Fmt.clock(startMinutes)}–${Fmt.clock(endMinutes)}"

    fun status(planned: PlannedTimes?): TimeStatus = when {
        adjustMinutes != 0 -> TimeStatus.ADJUSTED
        confirmedAsPlanned -> TimeStatus.AS_PLANNED
        planned != null && planned.start == startMinutes && planned.end == endMinutes && planned.breakMinutes == breakMinutes -> TimeStatus.AS_PLANNED
        else -> TimeStatus.ADJUSTED
    }
}

/** Planned times of a day (from the shift type), if it is a timed shift. */
data class PlannedTimes(val start: Int, val end: Int, val breakMinutes: Int) {
    val netHours: Double get() = TimeMath.netHours(start, end, breakMinutes)

    companion object {
        fun of(type: ShiftType?): PlannedTimes? {
            if (type == null || type.allDay) return null
            val s = type.startMinutes ?: return null
            val e = type.endMinutes ?: return null
            return PlannedTimes(s, e, type.breakMinutes)
        }
    }
}

enum class TimeStatus { OPEN, UPCOMING, AS_PLANNED, ADJUSTED }

/** Planned vacation block (from/to) with status. */
@Serializable
data class VacationPlan(
    val uuid: String = newId(),
    val title: String = "",
    val startDate: String = "",
    val endDate: String = "",
    /** "planned", "requested" or "approved". */
    val status: String = PLANNED,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
) {
    /** All calendar days of the block (max. 120). */
    val dayKeys: List<String>
        get() {
            val s = DayKey.date(startDate) ?: return emptyList()
            val e = DayKey.date(endDate) ?: return emptyList()
            if (s.isAfter(e)) return emptyList()
            return DayKey.range(s, e, 120).map(DayKey::key)
        }

    /** Workdays (Mon–Fri without public holidays) that count as vacation days. */
    val workdays: Int
        get() = dayKeys.count { key ->
            val d = DayKey.date(key) ?: return@count false
            d.dayOfWeek.value <= 5 && !Holidays.isHoliday(key)
        }

    companion object {
        const val PLANNED = "planned"
        const val REQUESTED = "requested"
        const val APPROVED = "approved"
    }
}

/** Whole persisted data set (data.json). */
@Serializable
data class PlanData(
    val shiftTypes: List<ShiftType> = emptyList(),
    val shifts: List<Shift> = emptyList(),
    val wishes: List<DayWish> = emptyList(),
    val swaps: List<ShiftSwap> = emptyList(),
    val timeEntries: List<TimeEntry> = emptyList(),
    val vacations: List<VacationPlan> = emptyList(),
)

/** A set alarm (port of AlarmStore.swift's ScheduledAlarm). */
@Serializable
data class ScheduledAlarm(
    val id: Int,
    val dayKey: String,
    /** Epoch millis. */
    val fire: Long,
    val code: String,
    val shiftStart: String,
)
