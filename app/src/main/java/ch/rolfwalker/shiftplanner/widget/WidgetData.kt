package ch.rolfwalker.shiftplanner.widget

import android.content.Context
import ch.rolfwalker.shiftplanner.core.AlarmStore
import ch.rolfwalker.shiftplanner.core.AppJson
import ch.rolfwalker.shiftplanner.core.AppLanguage
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.DisplayedPlan
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Lang
import ch.rolfwalker.shiftplanner.core.SharedPlanStore
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.TimeMath
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/*
 * Widget data, port of WidgetData.swift and WidgetIntent.swift.
 * iOS has one widget kind with a configuration intent; Android has one widget per family, each with its own
 * configuration (stored per appWidgetId).
 */

// ---- Configuration (WidgetIntent.swift) ---------------------------------------------------------------------------

/** Settings of one placed widget. Defaults as in ShiftWidgetIntent. */
@Serializable
internal data class WidgetConf(
    /** "auto" (follows the plan shown in the app), "own" or the id of a shared plan. */
    val plan: String = PLAN_AUTO,
    /** Small: next | today | countdown. */
    val small: String = "next",
    /** Medium: twoDays | week. */
    val medium: String = "twoDays",
    /** Large: week | twoWeeks | month. */
    val large: String = "week",
    /** Extra large (iPad family on iOS): month | week. */
    val extraLarge: String = "month",
    val showImages: Boolean = true,
    val showTimes: Boolean = true,
    val showHours: Boolean = true,
    val showFree: Boolean = true,
) {
    companion object {
        const val PLAN_AUTO = "auto"
        const val PLAN_OWN = "own"
    }
}

internal object WidgetConfStore {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    private fun key(id: Int) = "widget-$id"

    fun load(ctx: Context, appWidgetId: Int): WidgetConf =
        prefs(ctx).getString(key(appWidgetId), null)
            ?.let { runCatching { AppJson.decodeFromString(WidgetConf.serializer(), it) }.getOrNull() } ?: WidgetConf()

    fun save(ctx: Context, appWidgetId: Int, conf: WidgetConf) {
        prefs(ctx).edit().putString(key(appWidgetId), AppJson.encodeToString(WidgetConf.serializer(), conf)).apply()
    }

    fun remove(ctx: Context, appWidgetIds: IntArray) {
        val e = prefs(ctx).edit()
        appWidgetIds.forEach { e.remove(key(it)) }
        e.apply()
    }
}

/** Texts that the shared string table (core/Strings.kt) doesn't contain yet. */
internal fun tr(de: String, en: String) = if (Lang.current == AppLanguage.EN) en else de

// ---- Snapshot (WidgetData.swift) ----------------------------------------------------------------------------------

/** Where the shift image comes from: a JPEG file plus a cache key that changes when the image changes. */
internal data class ImageRef(val file: File, val key: String)

internal data class ShiftInfo(
    val code: String,
    val name: String,
    val colorHex: String,
    val allDay: Boolean,
    val start: LocalDateTime?,
    val end: LocalDateTime?,
    val timeRange: String,
    val hours: Double,
    val image: ImageRef?,
    /** Alarm time of the set shift alarm (own plan only). */
    val alarm: LocalDateTime? = null,
) {
    /** Alarm time as long as the alarm hasn't rung yet. */
    fun alarm(now: LocalDateTime): LocalDateTime? = alarm?.takeIf { it.isAfter(now) && !allDay }
}

internal data class DayInfo(val key: String, val date: LocalDate, val shift: ShiftInfo?) {
    fun label(now: LocalDateTime): String {
        val today = now.toLocalDate()
        return when (date) {
            today -> L("Heute")
            today.plusDays(1) -> L("Morgen")
            else -> Fmt.weekdayDateShort(date)
        }
    }
}

internal class WidgetSnapshot(val now: LocalDateTime, val days: List<DayInfo>) {
    private val todayKey get() = DayKey.key(now.toLocalDate())

    val today: DayInfo? get() = days.firstOrNull { it.key == todayKey }
    val tomorrow: DayInfo? get() = DayKey.key(now.toLocalDate().plusDays(1)).let { k -> days.firstOrNull { it.key == k } }

    /** Running or next work shift. */
    val upcomingWork: DayInfo?
        get() = days.firstOrNull { d ->
            val s = d.shift ?: return@firstOrNull false
            !s.allDay && s.end != null && s.end.isAfter(now)
        }

    fun days(from: LocalDate, count: Int): List<DayInfo> {
        val key = DayKey.key(from)
        val i = days.indexOfFirst { it.key == key }
        if (i < 0) return emptyList()
        return days.subList(i, minOf(days.size, i + count))
    }

    companion object {
        /** From the Monday of the week containing the 1st of the month to six weeks after the current week's Monday. */
        private fun range(now: LocalDateTime): Pair<LocalDate, LocalDate> {
            val today = now.toLocalDate()
            val from = DayKey.weekStart(DayKey.monthStart(today))
            val to = DayKey.weekStart(today).plusDays(7L * 6 - 1)
            return from to to
        }

        private fun days(from: LocalDate, to: LocalDate, shifts: Map<String, ShiftInfo>): List<DayInfo> =
            DayKey.range(from, to).map { d -> DayKey.key(d).let { DayInfo(it, d, shifts[it]) } }

        /** Resolves the widget's plan choice to a shared plan id, or null for the own plan. */
        fun sharedPlanId(choice: String): String? = when (choice) {
            WidgetConf.PLAN_OWN -> null
            WidgetConf.PLAN_AUTO -> DisplayedPlan.shared()?.id
            else -> SharedPlanStore.plans.firstOrNull { it.id == choice }?.id
        }

        fun load(conf: WidgetConf, now: LocalDateTime = LocalDateTime.now()): WidgetSnapshot {
            val planId = sharedPlanId(conf.plan)
            return if (planId != null) loadShared(planId, now, conf.showImages) else loadOwn(now, conf.showImages)
        }

        private fun loadOwn(now: LocalDateTime, withImages: Boolean): WidgetSnapshot {
            val (from, to) = range(now)
            val fromKey = DayKey.key(from)
            val toKey = DayKey.key(to)
            val zone = ZoneId.systemDefault()
            val alarms = AlarmStore.load().filter { it.fire > System.currentTimeMillis() }.associateBy { it.dayKey }
            val byDate = HashMap<String, ShiftInfo>()
            for (p in Store.current) {
                if (p.date < fromKey || p.date > toKey || byDate.containsKey(p.date)) continue
                val t = p.type
                byDate[p.date] = ShiftInfo(
                    code = t.code, name = t.name, colorHex = t.colorHex, allDay = t.allDay,
                    start = p.start, end = p.end, timeRange = t.timeRange, hours = t.netHours,
                    image = if (withImages && t.hasImage) ImageRef(ShiftImages.file(t.uuid), "own-${t.uuid}-${t.imageVersion}") else null,
                    alarm = alarms[p.date]?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it.fire), zone) },
                )
            }
            return WidgetSnapshot(now, days(from, to, byDate))
        }

        private fun loadShared(planId: String, now: LocalDateTime, withImages: Boolean): WidgetSnapshot {
            val (from, to) = range(now)
            val byDate = HashMap<String, ShiftInfo>()
            val plan = SharedPlanStore.plans.firstOrNull { it.id == planId }
            if (plan != null) for (s in plan.shifts) {
                if (byDate.containsKey(s.date)) continue
                val day = DayKey.date(s.date) ?: continue
                val sm = s.startTime?.let(TimeMath::minutes)
                val em = s.endTime?.let(TimeMath::minutes)
                val start = if (s.allDay || sm == null) null else day.atStartOfDay().plusMinutes(sm.toLong())
                val end = if (s.allDay || em == null || sm == null) null
                else day.atStartOfDay().plusMinutes(em.toLong()).let { if (em <= sm) it.plusDays(1) else it }
                val range = s.timeRange.ifEmpty {
                    if (s.allDay || s.startTime == null || s.endTime == null) L("ganztags") else "${Fmt.clock(s.startTime)}–${Fmt.clock(s.endTime)}"
                }
                val img = if (withImages && s.imageKey != null) SharedPlanStore.imageFile(planId, s.imageKey)
                    .takeIf { it.exists() }?.let { ImageRef(it, "sp-$planId-${s.imageKey}-${it.lastModified()}") } else null
                byDate[s.date] = ShiftInfo(s.code, s.name, s.colorHex, s.allDay, start, end, range, s.hours ?: 0.0, img)
            }
            return WidgetSnapshot(now, days(from, to, byDate))
        }
    }
}

internal fun weekHours(days: List<DayInfo>) = days.sumOf { it.shift?.hours ?: 0.0 }

/** Like SwiftUI `Text(date, style: .relative)`: "2 Std., 15 Min." (two largest units). */
internal fun relativeText(from: LocalDateTime, to: LocalDateTime): String {
    val mins = maxOf(0L, java.time.Duration.between(from, to).toMinutes())
    val d = mins / 1440
    val h = (mins % 1440) / 60
    val m = mins % 60
    val en = Lang.current == AppLanguage.EN
    fun days(n: Long) = if (en) (if (n == 1L) "$n day" else "$n days") else (if (n == 1L) "$n Tag" else "$n Tage")
    fun hours(n: Long) = if (en) "$n hr" else "$n Std."
    fun minutes(n: Long) = if (en) "$n min" else "$n Min."
    return when {
        d > 0 -> if (h > 0) "${days(d)}, ${hours(h)}" else days(d)
        h > 0 -> if (m > 0) "${hours(h)}, ${minutes(m)}" else hours(h)
        else -> minutes(m)
    }
}
