package ch.rolfwalker.shiftplanner.services

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.util.Log
import androidx.core.content.ContextCompat
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.PlannedShift
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.notify.epochMillis
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.Executors

/** A calendar the app may write to. */
data class CalendarInfo(val id: Long, val name: String, val account: String, val color: Int)

/**
 * Keeps a calendar (CalendarContract; EventKit on iOS) in sync with the shifts. Like on iOS, entries are recognised by
 * a marker in the description (`shiftplanner:yyyy-MM-dd`), so no duplicates appear even with several devices; the event
 * ids are additionally stored on the shifts ([Store.setCalendarEventIds]).
 *
 * [sync] and [removeAllEvents] run on a background thread (calendar provider I/O) in the order they are called.
 */
object CalendarSync {
    private const val TAG = "CalendarSync"
    const val MARKER = "shiftplanner:"
    const val CALENDAR_TITLE = "Shiftplanner"
    private const val SERVER_MARKER = "Geplant mit Schichtklar"

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Calendars that allow changes, sorted by name. */
    fun writableCalendars(context: Context): List<CalendarInfo> {
        if (!hasPermission(context)) return emptyList()
        val out = ArrayList<CalendarInfo>()
        runCatching {
            context.contentResolver.query(
                Calendars.CONTENT_URI,
                arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.CALENDAR_COLOR),
                "${Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${Calendars.VISIBLE} = 1",
                arrayOf(Calendars.CAL_ACCESS_CONTRIBUTOR.toString()), null,
            )?.use { c ->
                while (c.moveToNext()) out += CalendarInfo(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getInt(3))
            }
        }.onFailure { Log.w(TAG, "calendars", it) }
        return out.sortedBy { it.name.lowercase() }
    }

    /**
     * Creates the app calendar «Shiftplanner» and returns its id. iOS prefers the iCloud source; Android apps can only
     * create calendars in a local account (not synced to Google) – an existing local «Shiftplanner» calendar is reused.
     */
    fun createAppCalendar(context: Context): Long? {
        if (!hasPermission(context)) return null
        val cr = context.contentResolver
        runCatching {
            cr.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID),
                "${Calendars.ACCOUNT_TYPE} = ? AND ${Calendars.ACCOUNT_NAME} = ? AND ${Calendars.NAME} = ?",
                arrayOf(CalendarContract.ACCOUNT_TYPE_LOCAL, CALENDAR_TITLE, CALENDAR_TITLE), null)?.use { c ->
                if (c.moveToFirst()) return c.getLong(0)
            }
        }
        return runCatching {
            val values = ContentValues().apply {
                put(Calendars.ACCOUNT_NAME, CALENDAR_TITLE)
                put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                put(Calendars.NAME, CALENDAR_TITLE)
                put(Calendars.CALENDAR_DISPLAY_NAME, CALENDAR_TITLE)
                put(Calendars.CALENDAR_COLOR, 0xFFFF9500.toInt())
                put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
                put(Calendars.OWNER_ACCOUNT, CALENDAR_TITLE)
                put(Calendars.VISIBLE, 1)
                put(Calendars.SYNC_EVENTS, 1)
                put(Calendars.CALENDAR_TIME_ZONE, ZoneId.systemDefault().id)
            }
            cr.insert(asSyncAdapter(Calendars.CONTENT_URI), values)?.let { ContentUris.parseId(it) }
        }.onFailure { Log.w(TAG, "create calendar", it) }.getOrNull()
    }

    /** Matches the calendar with the shifts (create, update, remove duplicates and orphans). Runs in the background. */
    fun sync(context: Context, shifts: List<PlannedShift>) {
        val ctx = context.applicationContext
        val calendarId = Settings.calendarID.toLongOrNull() ?: return
        if (!hasPermission(ctx)) return
        val knownIds = shifts.associate { it.date to it.shift.calendarEventId }
        io.execute {
            val ids = runCatching { syncNow(ctx, calendarId, shifts) }.onFailure { Log.w(TAG, "sync", it) }.getOrNull() ?: return@execute
            val changed = ids.filter { (k, v) -> knownIds[k] != v }
            if (changed.isNotEmpty()) main.post { Store.setCalendarEventIds(changed) }
        }
    }

    /** Removes all entries created by the app (e.g. when switching off or deleting everything). Runs in the background. */
    fun removeAllEvents(context: Context) {
        val ctx = context.applicationContext
        val calendarId = Settings.calendarID.toLongOrNull() ?: return
        if (!hasPermission(ctx)) return
        val withIds = Store.data.shifts.filter { it.calendarEventId != null }.associate { it.date to null as Long? }
        io.execute {
            runCatching {
                val now = System.currentTimeMillis()
                val events = query(ctx, calendarId, now - 365 * 86_400_000L, now + 3 * 365 * 86_400_000L)
                val local = isLocal(ctx, calendarId)
                for (e in events.values.flatten()) delete(ctx, e.id, local)
            }.onFailure { Log.w(TAG, "remove", it) }
            if (withIds.isNotEmpty()) main.post { Store.setCalendarEventIds(withIds) }
        }
    }

    /** Waits (max. 30 s) until everything queued so far is written. Not on the main thread. */
    fun await() { runCatching { io.submit {}.get(30, java.util.concurrent.TimeUnit.SECONDS) } }

    // ---- internals --------------------------------------------------------------------------------------------

    private data class Ev(val id: Long, val title: String?, val description: String?, val allDay: Boolean, val start: Long, val end: Long)

    /** Returns date → event id of the synced shifts. */
    private fun syncNow(ctx: Context, calendarId: Long, shifts: List<PlannedShift>): Map<String, Long?> {
        val today = LocalDate.now()
        val from = today.minusDays(31)
        val to = from.plusDays(370)
        val fromKey = DayKey.key(from)
        val toKey = DayKey.key(to)
        // One extra day on both sides: all-day events are stored at UTC midnight.
        val existing = query(ctx, calendarId, from.minusDays(1).atStartOfDay().epochMillis(), to.plusDays(2).atStartOfDay().epochMillis())
            .mapValues { it.value.toMutableList() }
        val local = isLocal(ctx, calendarId)
        val cr = ctx.contentResolver
        val result = HashMap<String, Long?>()
        val wanted = HashSet<String>()

        // The server may write into the very same calendar (e.g. via DAVx5). Those days are already there: no second entry.
        val fromServer = if (ServerSync.connected) serverDays(ctx, calendarId, from, to) else emptySet()

        for (s in shifts) {
            if (s.date in fromServer) continue // an own entry of that day is removed below
            if (s.date < fromKey || s.date > toKey) continue
            wanted += s.date
            val events = existing[s.date] ?: mutableListOf()
            val event = events.removeFirstOrNull()
            for (extra in events) delete(ctx, extra.id, local)
            val values = values(s, calendarId) ?: continue
            if (event == null) {
                result[s.date] = runCatching { cr.insert(Events.CONTENT_URI, values)?.let { ContentUris.parseId(it) } }
                    .onFailure { Log.w(TAG, "insert ${s.date}", it) }.getOrNull()
            } else {
                if (differs(event, values)) runCatching { cr.update(ContentUris.withAppendedId(Events.CONTENT_URI, event.id), values, null, null) }
                    .onFailure { Log.w(TAG, "update ${s.date}", it) }
                result[s.date] = event.id
            }
        }
        for ((key, events) in existing) if (key !in wanted) for (e in events) delete(ctx, e.id, local)
        return result
    }

    private fun values(s: PlannedShift, calendarId: Long): ContentValues? {
        val type = s.type
        val title = "${type.code} · ${type.name}"
        var notes = "$MARKER${s.date}"
        if (!type.allDay && type.breakMinutes > 0) notes += "\n" + L("Pause %d Min", type.breakMinutes) + " · " + L("Netto %s Std.", DayKey.hoursString(type.netHours))
        val v = ContentValues()
        v.put(Events.CALENDAR_ID, calendarId)
        v.put(Events.TITLE, title)
        v.put(Events.DESCRIPTION, notes)
        if (type.allDay) {
            // All-day events: UTC midnight to the next UTC midnight.
            val start = s.day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            v.put(Events.ALL_DAY, 1)
            v.put(Events.DTSTART, start)
            v.put(Events.DTEND, start + 86_400_000L)
            v.put(Events.EVENT_TIMEZONE, "UTC")
            v.put(Events.AVAILABILITY, Events.AVAILABILITY_FREE)
        } else {
            val start = s.start?.epochMillis() ?: return null
            val end = s.end?.epochMillis() ?: return null
            v.put(Events.ALL_DAY, 0)
            v.put(Events.DTSTART, start)
            v.put(Events.DTEND, end)
            v.put(Events.EVENT_TIMEZONE, ZoneId.systemDefault().id)
            v.put(Events.AVAILABILITY, Events.AVAILABILITY_BUSY)
        }
        return v
    }

    private fun differs(e: Ev, v: ContentValues): Boolean =
        e.title != v.getAsString(Events.TITLE) || e.description != v.getAsString(Events.DESCRIPTION) ||
            e.allDay != (v.getAsInteger(Events.ALL_DAY) == 1) || e.start != v.getAsLong(Events.DTSTART) || e.end != v.getAsLong(Events.DTEND)

    /** Events of the app (with marker) in the calendar, grouped by day key. */
    private fun query(ctx: Context, calendarId: Long, from: Long, to: Long): Map<String, List<Ev>> {
        val out = HashMap<String, MutableList<Ev>>()
        ctx.contentResolver.query(
            Events.CONTENT_URI,
            arrayOf(Events._ID, Events.TITLE, Events.DESCRIPTION, Events.ALL_DAY, Events.DTSTART, Events.DTEND),
            "${Events.CALENDAR_ID} = ? AND ${Events.DELETED} = 0 AND ${Events.DTSTART} >= ? AND ${Events.DTSTART} < ? AND ${Events.DESCRIPTION} LIKE ?",
            arrayOf(calendarId.toString(), from.toString(), to.toString(), "%$MARKER%"), Events.DTSTART,
        )?.use { c ->
            while (c.moveToNext()) {
                val desc = c.getString(2)
                val key = dateKey(desc) ?: continue
                out.getOrPut(key) { mutableListOf() } += Ev(c.getLong(0), c.getString(1), desc, c.getInt(3) == 1, c.getLong(4), if (c.isNull(5)) 0 else c.getLong(5))
            }
        }
        return out
    }

    /** Days with an entry written by the server (its descriptions end with [SERVER_MARKER]). */
    private fun serverDays(ctx: Context, calendarId: Long, from: LocalDate, to: LocalDate): Set<String> {
        val out = HashSet<String>()
        ctx.contentResolver.query(
            Events.CONTENT_URI, arrayOf(Events.DTSTART, Events.ALL_DAY),
            "${Events.CALENDAR_ID} = ? AND ${Events.DELETED} = 0 AND ${Events.DTSTART} >= ? AND ${Events.DTSTART} < ? AND ${Events.DESCRIPTION} LIKE ?",
            arrayOf(calendarId.toString(), from.minusDays(1).atStartOfDay().epochMillis().toString(), to.plusDays(2).atStartOfDay().epochMillis().toString(), "%$SERVER_MARKER%"), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val zone = if (c.getInt(1) == 1) ZoneOffset.UTC else ZoneId.systemDefault()
                out += DayKey.key(java.time.Instant.ofEpochMilli(c.getLong(0)).atZone(zone).toLocalDate())
            }
        }
        return out
    }

    private fun dateKey(notes: String?): String? {
        notes ?: return null
        val i = notes.indexOf(MARKER)
        if (i < 0) return null
        val key = notes.substring(i + MARKER.length).take(10)
        return if (DayKey.date(key) == null) null else key
    }

    private fun isLocal(ctx: Context, calendarId: Long): Boolean = runCatching {
        ctx.contentResolver.query(ContentUris.withAppendedId(Calendars.CONTENT_URI, calendarId), arrayOf(Calendars.ACCOUNT_TYPE), null, null, null)?.use { c ->
            c.moveToFirst() && c.getString(0) == CalendarContract.ACCOUNT_TYPE_LOCAL
        } ?: false
    }.getOrDefault(false)

    /** Local calendars have no sync adapter to purge deleted rows: delete them for good as "sync adapter". */
    private fun delete(ctx: Context, id: Long, local: Boolean) {
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, id)
        runCatching {
            if (local) {
                val c = ctx.contentResolver.query(uri, arrayOf(Events.ACCOUNT_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                ctx.contentResolver.delete(asSyncAdapter(uri, c ?: CALENDAR_TITLE), null, null)
            } else {
                ctx.contentResolver.delete(uri, null, null)
            }
        }.onFailure { Log.w(TAG, "delete $id", it) }
    }

    private fun asSyncAdapter(uri: Uri, account: String = CALENDAR_TITLE): Uri = uri.buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, account)
        .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()
}
