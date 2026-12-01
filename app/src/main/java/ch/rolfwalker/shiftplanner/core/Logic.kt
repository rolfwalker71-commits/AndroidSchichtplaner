package ch.rolfwalker.shiftplanner.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.ConcurrentHashMap

/** Helpers for times in minutes since midnight (TimeMath.swift). */
object TimeMath {
    fun netHours(start: Int, end: Int, breakMinutes: Int): Double {
        var span = end - start
        if (span <= 0) span += 24 * 60
        return maxOf(0, span - breakMinutes) / 60.0
    }

    /** Minutes inside the night window (e.g. 23:00–06:00); shifts over midnight are handled. */
    fun nightMinutes(start: Int, end: Int, nightStart: Int, nightEnd: Int): Int {
        val e = if (end <= start) end + 24 * 60 else end
        var total = 0
        for (dayOffset in -1..1) {
            val ws = nightStart + dayOffset * 24 * 60
            val we = nightEnd + (dayOffset + 1) * 24 * 60
            total += maxOf(0, minOf(e, we) - maxOf(start, ws))
        }
        return total
    }

    /** "06:30" from minutes. */
    fun clock(minutes: Int): String {
        val m = ((minutes % 1440) + 1440) % 1440
        return "%02d:%02d".format(m / 60, m % 60)
    }

    /** "06:30" → 390. */
    fun minutes(hhmm: String): Int? {
        val p = hhmm.split(":").mapNotNull { it.trim().toIntOrNull() }
        return if (p.size == 2) p[0] * 60 + p[1] else null
    }
}

enum class HolidayRegion(val raw: String, val title: String) {
    NONE("none", "Keine"), URI("uri", "Kanton Uri"), FEDERAL("federal", "Schweiz (Bund)");

    companion object { fun of(raw: String?) = entries.firstOrNull { it.raw == raw } ?: URI }
}

/** Public holidays, computed (Easter after Gauss/Meeus). Port of Holidays.swift. */
object Holidays {
    private sealed interface Rule {
        data class Fixed(val month: Int, val day: Int) : Rule
        data class Easter(val offset: Int) : Rule
    }

    /** (German name as translation key, rule) */
    private val catalog: List<Pair<String, Rule>> = listOf(
        "Neujahr" to Rule.Fixed(1, 1),
        "Dreikönigstag" to Rule.Fixed(1, 6),
        "Josefstag" to Rule.Fixed(3, 19),
        "Karfreitag" to Rule.Easter(-2),
        "Ostermontag" to Rule.Easter(1),
        "Auffahrt" to Rule.Easter(39),
        "Pfingstmontag" to Rule.Easter(50),
        "Fronleichnam" to Rule.Easter(60),
        "Nationalfeiertag" to Rule.Fixed(8, 1),
        "Mariä Himmelfahrt" to Rule.Fixed(8, 15),
        "Allerheiligen" to Rule.Fixed(11, 1),
        "Mariä Empfängnis" to Rule.Fixed(12, 8),
        "Weihnachten" to Rule.Fixed(12, 25),
        "Stephanstag" to Rule.Fixed(12, 26),
    )

    private val regions: Map<HolidayRegion, Set<String>> = mapOf(
        HolidayRegion.URI to catalog.map { it.first }.toSet(),
        HolidayRegion.FEDERAL to setOf("Neujahr", "Nationalfeiertag", "Weihnachten"),
    )

    val region: HolidayRegion get() = HolidayRegion.of(Settings.holidayRegion)

    private val cache = ConcurrentHashMap<String, Map<String, String>>()

    /** Day key → German holiday name. */
    fun table(year: Int, region: HolidayRegion = this.region): Map<String, String> {
        val names = regions[region] ?: return emptyMap()
        return cache.getOrPut("${region.raw}-$year") {
            val easter = easterSunday(year)
            buildMap {
                for ((name, rule) in catalog) if (name in names) {
                    val d = when (rule) {
                        is Rule.Fixed -> LocalDate.of(year, rule.month, rule.day)
                        is Rule.Easter -> easter.plusDays(rule.offset.toLong())
                    }
                    put(DayKey.key(d), name)
                }
            }
        }
    }

    /** Name in the app language if the day is a public holiday. */
    fun name(key: String): String? {
        val year = key.take(4).toIntOrNull() ?: return null
        return table(year)[key]?.let { L(it) }
    }

    fun isHoliday(key: String) = name(key) != null

    data class Entry(val key: String, val date: LocalDate, val name: String)

    fun list(year: Int): List<Entry> = table(year).keys.sorted().mapNotNull { k ->
        val d = DayKey.date(k) ?: return@mapNotNull null
        Entry(k, d, name(k) ?: return@mapNotNull null)
    }

    private fun easterSunday(year: Int): LocalDate {
        val a = year % 19; val b = year / 100; val c = year % 100
        val d = b / 4; val e = b % 4; val f = (b + 8) / 25; val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4; val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(year, month, day)
    }
}

/** Working time settings. Surcharges are placeholders (port of WorkTime.swift). */
data class WorkTimeConfig(
    val pensumPercent: Double = Settings.double(Settings.Key.workPensum, 100.0),
    val weeklyHours: Double = Settings.double(Settings.Key.workWeeklyHours, 42.0),
    val carryOverHours: Double = Settings.double(Settings.Key.workCarryOver, 0.0),
    val vacationDaysPerYear: Double = Settings.double(Settings.Key.workVacationDays, 25.0),
    val nightStart: Int = Settings.double(Settings.Key.nightStartMinutes, 23 * 60.0).toInt(),
    val nightEnd: Int = Settings.double(Settings.Key.nightEndMinutes, 6 * 60.0).toInt(),
    val nightPercent: Double = Settings.double(Settings.Key.nightPercent, 10.0),
    val saturdayPercent: Double = Settings.double(Settings.Key.saturdayPercent, 0.0),
    val sundayPercent: Double = Settings.double(Settings.Key.sundayPercent, 25.0),
    val holidayPercent: Double = Settings.double(Settings.Key.holidayPercent, 25.0),
) {
    /** Target per workday (Mon–Fri) according to the pensum. */
    val dailyTarget: Double get() = weeklyHours * pensumPercent / 100 / 5
}

data class MonthBalance(
    var target: Double = 0.0,
    var worked: Double = 0.0,
    var vacationCredit: Double = 0.0,
    var nightBonus: Double = 0.0,
    var weekendBonus: Double = 0.0,
    var holidayBonus: Double = 0.0,
    var workDays: Int = 0,
    var vacationDays: Int = 0,
) {
    val bonus: Double get() = nightBonus + weekendBonus + holidayBonus
    val actual: Double get() = worked + vacationCredit + bonus
    val balance: Double get() = actual - target
}

object WorkTime {
    /**
     * Month balance: target (workdays without holidays), actual (shifts, vacation as credit) and surcharges as time credit.
     * Recorded times ([entries]) replace the planned shift times of the day.
     */
    fun month(month: LocalDate, types: Map<String, ShiftType>, config: WorkTimeConfig, entries: Map<String, TimeEntry> = emptyMap()): MonthBalance {
        val b = MonthBalance()
        val start = DayKey.monthStart(month)
        val count = YearMonth.from(start).lengthOfMonth()
        for (i in 0 until count) {
            val day = start.plusDays(i.toLong())
            val key = DayKey.key(day)
            val dow = day.dayOfWeek
            val isWeekday = dow.value <= 5
            val holiday = Holidays.isHoliday(key)
            if (isWeekday && !holiday) b.target += config.dailyTarget

            val type = types[key]
            val entry = entries[key]
            var hours: Double? = null
            var night = 0
            if (entry != null) {
                hours = entry.netHours
                night = TimeMath.nightMinutes(entry.startMinutes, entry.endMinutes, config.nightStart, config.nightEnd)
            } else if (type != null && type.kind.isWork) {
                hours = type.netHours
                night = type.nightMinutes(config.nightStart, config.nightEnd)
            }

            if (hours != null) {
                b.workDays += 1
                b.worked += hours
                b.nightBonus += night / 60.0 * config.nightPercent / 100
                val dayPercent = if (holiday) maxOf(config.holidayPercent, if (dow == DayOfWeek.SUNDAY) config.sundayPercent else 0.0)
                else when (dow) { DayOfWeek.SUNDAY -> config.sundayPercent; DayOfWeek.SATURDAY -> config.saturdayPercent; else -> 0.0 }
                if (holiday) b.holidayBonus += hours * dayPercent / 100 else b.weekendBonus += hours * dayPercent / 100
            } else if (type?.kind == ShiftKind.VACATION) {
                b.vacationDays += 1
                if (isWeekday && !holiday) b.vacationCredit += config.dailyTarget
            }
        }
        return b
    }

    /** Balance from the start of the year (incl. carry-over) up to and including [month]. */
    fun cumulativeBalance(month: LocalDate, types: Map<String, ShiftType>, config: WorkTimeConfig, entries: Map<String, TimeEntry> = emptyMap()): Double {
        var total = config.carryOverHours
        for (m in 1..month.monthValue) total += month(LocalDate.of(month.year, m, 1), types, config, entries).balance
        return total
    }

    /** Vacation days in the year (all scheduled vacation shifts). */
    fun vacationDaysTaken(year: Int, types: Map<String, ShiftType>): Int =
        types.count { (k, t) -> k.startsWith("$year-") && t.kind == ShiftKind.VACATION }

    /** Hours with sign, e.g. "+3,5" or "−2". */
    fun signedHours(h: Double): String {
        if (Math.round(h * 10) == 0L) return "0"
        return (if (h < 0) "−" else "+") + DayKey.hoursString(kotlin.math.abs(h))
    }
}

data class YearStats(
    val year: Int,
    var workDays: Int = 0,
    var nightShifts: Int = 0,
    var earlyShifts: Int = 0,
    var lateShifts: Int = 0,
    var offDays: Int = 0,
    var vacationDays: Int = 0,
    var unplannedDays: Int = 0,
    var hours: Double = 0.0,
    var weekendsTotal: Int = 0,
    var weekendsWorked: Int = 0,
    var holidaysTotal: Int = 0,
    var holidaysOnWeekdays: Int = 0,
    var holidaysWorked: Int = 0,
    /** Count per shift type uuid. */
    val perType: MutableMap<String, Int> = mutableMapOf(),
) {
    val weekendsFree: Int get() = weekendsTotal - weekendsWorked

    companion object {
        fun compute(year: Int, types: Map<String, ShiftType>): YearStats {
            val s = YearStats(year)
            val all = HashSet<String>(); val worked = HashSet<String>()
            var day = LocalDate.of(year, 1, 1)
            val end = LocalDate.of(year, 12, 31)
            while (!day.isAfter(end)) {
                val key = DayKey.key(day)
                val dow = day.dayOfWeek
                val isWeekend = dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY
                val holiday = Holidays.isHoliday(key)
                val type = types[key]
                val weekendID = if (isWeekend) DayKey.key(if (dow == DayOfWeek.SATURDAY) day else day.minusDays(1)) else null
                if (weekendID != null) all += weekendID
                if (holiday) { s.holidaysTotal++; if (!isWeekend) s.holidaysOnWeekdays++ }
                if (type != null) {
                    s.perType[type.uuid] = (s.perType[type.uuid] ?: 0) + 1
                    when (type.kind) {
                        ShiftKind.EARLY -> s.earlyShifts++
                        ShiftKind.LATE -> s.lateShifts++
                        ShiftKind.NIGHT -> s.nightShifts++
                        ShiftKind.OFF -> s.offDays++
                        ShiftKind.VACATION -> s.vacationDays++
                    }
                    if (type.kind.isWork) {
                        s.workDays++
                        s.hours += type.netHours
                        if (weekendID != null) worked += weekendID
                        if (holiday) s.holidaysWorked++
                    }
                } else s.unplannedDays++
                day = day.plusDays(1)
            }
            s.weekendsTotal = all.size
            s.weekendsWorked = worked.size
            return s
        }
    }
}

/** Demo shift types (from the PWA). They stay available as a catalogue (ShiftTemplate.swift). */
data class ShiftTemplate(
    val code: String,
    val name: String,
    val startTime: String?,
    val endTime: String?,
    val breakMinutes: Int,
    val allDay: Boolean,
    val colorHex: String,
    val scene: String,
    val showCodeInImage: Boolean,
) {
    val timeRange: String get() = if (allDay || startTime == null || endTime == null) L("ganztags") else "${Fmt.clock(startTime)}–${Fmt.clock(endTime)}"

    /** Creates a real shift type (names in the selected language). */
    fun makeType(sortOrder: Int) = ShiftType(
        code = code, name = L(name), startTime = startTime, endTime = endTime, breakMinutes = breakMinutes,
        allDay = allDay, colorHex = colorHex, sceneDescription = L(scene), showCodeInImage = showCodeInImage, sortOrder = sortOrder,
    )

    companion object {
        val demo = listOf(
            ShiftTemplate("F", "Frühdienst", "06:00", "14:45", 30, false, "#F0C27B", "Kaffee im Restaurant am Morgen", true),
            ShiftTemplate("F2", "F2 Früh", "06:30", "15:14", 30, false, "#E8A87C", "Frühstück mit Croissant und Kaffee", true),
            ShiftTemplate("F3", "F3 Früh", "06:30", "15:14", 30, false, "#EFB78A", "Croissant im Morgenlicht", true),
            ShiftTemplate("F4", "F4 Früh", "06:30", "15:14", 30, false, "#E39D6E", "Frühstückstablett im Gang", true),
            ShiftTemplate("T", "Tagesdienst", "06:30", "15:24", 30, false, "#A8D5A2", "Suppe und Salat servieren", true),
            ShiftTemplate("S", "Spätdienst", "10:45", "18:30", 30, false, "#C4B5E8", "Abendservice im Sonnenuntergang", true),
            ShiftTemplate("S2", "S2 Spät", "10:46", "19:30", 30, false, "#B7A5E0", "Suppe und Orangensaft im Abendlicht", true),
            ShiftTemplate("S3", "S3 Spät", "10:46", "19:30", 30, false, "#CDBFEE", "Müesli und Saft zum Abend", true),
            ShiftTemplate("S4", "S4 Spät", "10:46", "19:30", 30, false, "#AE9BDD", "Pasta zum Abendessen", true),
            ShiftTemplate("Ferien", "Ferien", null, null, 0, true, "#7DCEA0", "Ferien am Strand", false),
            ShiftTemplate("Frei", "Frei", null, null, 0, true, "#E8D48A", "Häkeln auf dem Sofa", false),
        )

        fun defaults(): List<ShiftType> = demo.mapIndexed { i, t -> t.makeType(i) }
    }
}
