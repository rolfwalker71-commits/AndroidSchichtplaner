package ch.rolfwalker.shiftplanner.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.IsoFields
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** App language (selectable independently of the device language), port of Localization.swift. */
enum class AppLanguage(val raw: String) {
    SYSTEM("system"), DE("de"), EN("en");

    /** Concrete language; "system" follows the device language (German, otherwise English). */
    val resolved: AppLanguage
        get() = if (this != SYSTEM) this else if (Locale.getDefault().language == "de") DE else EN

    companion object { fun of(raw: String?) = entries.firstOrNull { it.raw == raw } ?: SYSTEM }
}

enum class DateFormatOption(val raw: String, val pattern: String, val shortPattern: String) {
    DMY("dmy", "dd.MM.yyyy", "dd.MM."),
    DMY_SLASH("dmySlash", "dd/MM/yyyy", "dd/MM"),
    MDY("mdy", "MM/dd/yyyy", "MM/dd"),
    ISO("iso", "yyyy-MM-dd", "MM-dd");

    companion object { fun of(raw: String?) = entries.firstOrNull { it.raw == raw } ?: DMY }
}

enum class TimeFormatOption(val raw: String) {
    H24("h24"), H12("h12");

    companion object { fun of(raw: String?) = entries.firstOrNull { it.raw == raw } ?: H24 }
}

object Lang {
    val current: AppLanguage get() = AppLanguage.of(Settings.language).resolved

    /** de-CH or en-CH: Swiss conventions (24 h, Monday as first day of the week). */
    val locale: Locale get() = if (current == AppLanguage.DE) Locale.forLanguageTag("de-CH") else Locale.forLanguageTag("en-CH")

    /** Translates a key (German source text, as on iOS) into the selected language. */
    fun string(key: String): String {
        val en = current == AppLanguage.EN
        AndroidTexts.map[key]?.let { return if (en) it.second else it.first }
        return if (en) Strings.en[key] ?: key else key
    }

    fun string(key: String, vararg args: Any?): String = String.format(locale, string(key), *args)
}

/** Shorthand for [Lang.string]: `L("Heute")`, `L("%d Tage", n)`. Keys are the German texts of the iOS app. */
fun L(key: String): String = Lang.string(key)
fun L(key: String, vararg args: Any?): String = Lang.string(key, *args)

/** Calendar days as "yyyy-MM-dd" keys; weeks start on Monday. Port of DayKey.swift (java.time instead of Date). */
object DayKey {
    fun key(date: LocalDate): String = date.toString()
    fun date(key: String): LocalDate? = runCatching { LocalDate.parse(key) }.getOrNull()
    val todayDate: LocalDate get() = LocalDate.now()
    val today: String get() = key(todayDate)

    fun weekStart(date: LocalDate): LocalDate = date.minusDays((date.dayOfWeek.value - 1).toLong())
    fun monthStart(date: LocalDate): LocalDate = date.withDayOfMonth(1)

    /** Days of a month, padded at the front with null up to Monday. */
    fun monthCells(month: LocalDate): List<LocalDate?> {
        val start = monthStart(month)
        val count = YearMonth.from(start).lengthOfMonth()
        val lead = start.dayOfWeek.value - 1
        return List(lead) { null } + (0 until count).map { start.plusDays(it.toLong()) }
    }

    /** Mo … So in the app language. */
    val weekdaySymbols: List<String>
        get() = DayOfWeek.entries.map { it.getDisplayName(TextStyle.SHORT_STANDALONE, Lang.locale).trimEnd('.') }

    fun weekOfYear(date: LocalDate): Int = date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)

    /** 7.5 → "7,5" (de) / "7.5" (en), at most one decimal. */
    fun hoursString(h: Double): String {
        val t = Math.round(h * 10) / 10.0
        val nf = java.text.NumberFormat.getNumberInstance(Lang.locale).apply { maximumFractionDigits = 1; minimumFractionDigits = 0 }
        return nf.format(t)
    }

    /** Every day from..to inclusive (max. [limit]). */
    fun range(from: LocalDate, to: LocalDate, limit: Int = 400): List<LocalDate> {
        val out = ArrayList<LocalDate>()
        var d = from
        while (!d.isAfter(to) && out.size < limit) { out += d; d = d.plusDays(1) }
        return out
    }
}

/** Date and time formats according to the settings (default dd.MM.yyyy and 24-hour clock). Port of `Fmt`. */
object Fmt {
    val dateOption: DateFormatOption get() = DateFormatOption.of(Settings.dateFormat)
    val timeOption: TimeFormatOption get() = TimeFormatOption.of(Settings.timeFormat)

    private val cache = ConcurrentHashMap<String, DateTimeFormatter>()
    private fun formatter(p: String): DateTimeFormatter {
        val loc = Lang.locale
        return cache.getOrPut("${loc.toLanguageTag()}|$p") { DateTimeFormatter.ofPattern(p, loc) }
    }

    fun pattern(p: String, d: LocalDate): String = formatter(p).format(d)
    fun pattern(p: String, d: LocalDateTime): String = formatter(p).format(d)

    fun date(d: LocalDate) = pattern(dateOption.pattern, d)
    fun dateShort(d: LocalDate) = pattern(dateOption.shortPattern, d)
    fun weekdayShort(d: LocalDate) = pattern("EEE", d)
    fun weekdayNarrow(d: LocalDate) = pattern("EEEEE", d)
    fun weekdayDate(d: LocalDate, wide: Boolean = false) = "${pattern(if (wide) "EEEE" else "EEE", d)}, ${date(d)}"
    fun weekdayDateShort(d: LocalDate) = "${pattern("EEE", d)} ${dateShort(d)}"
    fun monthYear(d: LocalDate) = pattern("LLLL yyyy", d)
    fun dayNumber(d: LocalDate) = d.dayOfMonth.toString()
    fun time(d: LocalDateTime) = pattern(if (timeOption == TimeFormatOption.H24) "HH:mm" else "h:mm a", d)
    fun time(t: LocalTime) = time(LocalDate.now().atTime(t))
    /** Date and time, e.g. "06.10.2026 18:30". */
    fun dateTime(d: LocalDateTime) = "${date(d.toLocalDate())} ${time(d)}"

    /** "06:30" in the selected time format. */
    fun clock(hhmm: String): String {
        if (timeOption != TimeFormatOption.H12) return hhmm
        val m = TimeMath.minutes(hhmm) ?: return hhmm
        return time(LocalTime.of(m / 60, m % 60))
    }

    fun clock(minutes: Int): String = clock(TimeMath.clock(minutes))
}
