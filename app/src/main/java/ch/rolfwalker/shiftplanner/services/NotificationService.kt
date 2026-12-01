package ch.rolfwalker.shiftplanner.services

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import ch.rolfwalker.shiftplanner.R
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.PlannedShift
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.notify.Channels
import ch.rolfwalker.shiftplanner.notify.NotificationActionReceiver
import ch.rolfwalker.shiftplanner.notify.ReminderReceiver
import ch.rolfwalker.shiftplanner.notify.epochMillis
import ch.rolfwalker.shiftplanner.notify.openAppIntent
import ch.rolfwalker.shiftplanner.notify.safeColor

/**
 * Local reminders for upcoming shifts (port of NotificationService.swift): the day before at [Settings.reminderTime],
 * N minutes before the start, and 10 minutes after the end a time-entry reminder with «Wie geplant».
 *
 * iOS hands the requests to the system (max. 64 pending). Android has no notification scheduler, so each reminder is an
 * exact AlarmManager alarm to [ReminderReceiver], which builds the notification from the current plan when it fires.
 * The same horizon as iOS is kept: only the next [LIMIT] reminders are scheduled; the rest follow on the next sync
 * (every app start/resume, plan change, boot).
 */
object NotificationService {
    private const val TAG = "NotificationService"
    /** iOS allows at most 64 pending local notifications; the app keeps 60. */
    private const val LIMIT = 60
    private const val PREFS = "notify_state"
    private const val KEY_SCHEDULED = "scheduledReminders"

    const val KIND_DAY = "day"
    const val KIND_START = "start"
    const val KIND_TIME = "time"
    const val KIND_TEST = "test"

    const val EXTRA_DATE = "date"
    const val EXTRA_KIND = "kind"
    const val EXTRA_LEAD = "lead"
    const val ACTION_REMIND = "ch.rolfwalker.shiftplanner.REMIND"
    const val ACTION_CONFIRM = "ch.rolfwalker.shiftplanner.CONFIRM_PLANNED"

    fun createChannels(context: Context) = Channels.create(context)

    /** Notifications are allowed (POST_NOTIFICATIONS granted and not switched off for the app). */
    fun isAuthorized(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    private data class Planned(val fire: Long, val date: String, val kind: String, val lead: Int)

    /** Plans all reminders anew. Call on the main thread (reads settings and the plan). */
    fun reschedule(context: Context, shifts: List<PlannedShift>) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Remove everything planned before (like removePendingNotificationRequests on iOS).
        for (entry in prefs.getStringSet(KEY_SCHEDULED, emptySet()).orEmpty()) {
            val p = entry.split("|")
            if (p.size == 4) am.cancel(pending(ctx, p[1], p[2], p[3].toIntOrNull() ?: 0))
        }
        prefs.edit().remove(KEY_SCHEDULED).apply()
        if (!isAuthorized(ctx)) return

        val now = System.currentTimeMillis()
        val dayBefore = Settings.dayBeforeReminder
        val time = Settings.reminderTime
        val lead = Settings.startReminderMinutes
        val planned = ArrayList<Planned>()
        for (s in shifts) {
            val type = s.type
            if (type.allDay) continue
            val start = s.start?.epochMillis() ?: continue
            if (start <= now) continue
            if (dayBefore) {
                val fire = s.day.minusDays(1).atStartOfDay().plusMinutes(time.toLong()).epochMillis()
                if (fire > now) planned += Planned(fire, s.date, KIND_DAY, 0)
            }
            if (lead > 0) {
                val fire = start - lead * 60_000L
                if (fire > now) planned += Planned(fire, s.date, KIND_START, lead)
            }
            // After the end of the shift: confirm or adjust the times.
            if (Settings.timeEntryReminder) {
                val end = s.end?.epochMillis()
                if (end != null && end + 10 * 60_000L > now) planned += Planned(end + 10 * 60_000L, s.date, KIND_TIME, 0)
            }
        }
        val chosen = planned.sortedBy { it.fire }.take(LIMIT)
        val saved = HashSet<String>()
        for (p in chosen) {
            runCatching {
                setExact(ctx, am, p.fire, pending(ctx, p.date, p.kind, p.lead))
                saved += "${p.fire}|${p.date}|${p.kind}|${p.lead}"
            }.onFailure { Log.w(TAG, "schedule ${p.date} ${p.kind}", it) }
        }
        prefs.edit().putStringSet(KEY_SCHEDULED, saved).apply()
    }

    /** Test notification after 5 seconds (like iOS). */
    fun sendTest(context: Context) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        runCatching { setExact(ctx, am, System.currentTimeMillis() + 5_000, pending(ctx, "", KIND_TEST, 0)) }
            .onFailure { post(ctx, "", KIND_TEST, 0) }
    }

    internal fun setExact(ctx: Context, am: AlarmManager, at: Long, pi: PendingIntent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Stable id per day and kind (also the notification id). */
    private fun requestCode(date: String, kind: String): Int {
        val k = when (kind) { KIND_DAY -> 0; KIND_START -> 1; KIND_TIME -> 2; else -> 3 }
        val day = DayKey.date(date)?.toEpochDay()?.toInt() ?: 0
        return day * 4 + k
    }

    private fun pending(ctx: Context, date: String, kind: String, lead: Int): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_REMIND)
            .putExtra(EXTRA_DATE, date).putExtra(EXTRA_KIND, kind).putExtra(EXTRA_LEAD, lead)
        return PendingIntent.getBroadcast(ctx, requestCode(date, kind), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Called by [ReminderReceiver] when a reminder is due: builds the notification from the current plan. */
    internal fun post(ctx: Context, date: String, kind: String, lead: Int) {
        if (!isAuthorized(ctx)) return
        val id = requestCode(date, kind)
        val b: NotificationCompat.Builder
        if (kind == KIND_TEST) {
            b = NotificationCompat.Builder(ctx, Channels.REMINDERS)
                .setContentTitle(L("Testmitteilung"))
                .setContentText(L("So erscheinen deine Schicht-Erinnerungen."))
                .setContentIntent(openAppIntent(ctx))
        } else {
            // The plan may have changed since scheduling: use what is planned now, skip if nothing fits any more.
            val shift = Store.shift(date) ?: return
            val type = shift.type
            if (type.allDay) return
            b = when (kind) {
                KIND_TIME -> NotificationCompat.Builder(ctx, Channels.TIME)
                    .setContentTitle(L("Schicht beendet: %s", type.code))
                    .setContentText(L("Deine Zeiten %s wie geplant bestätigen?", type.timeRange))
                    .setContentIntent(openAppIntent(ctx, 0, id))
                    .addAction(0, L("Wie geplant"), confirmIntent(ctx, date, id))
                    .addAction(0, L("Anpassen"), openAppIntent(ctx, 0, id))
                    .setGroup("times")
                else -> {
                    val title = if (kind == KIND_DAY) L("Morgen: %s", type.code) else L("In %d Min: %s", lead, type.code)
                    val body = body(shift, type)
                    NotificationCompat.Builder(ctx, Channels.REMINDERS)
                        .setContentTitle(title)
                        .setContentText(body)
                        .setContentIntent(openAppIntent(ctx, 0, id))
                        .setGroup("shifts")
                        .setCategory(NotificationCompat.CATEGORY_REMINDER)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .also { nb ->
                            // Shift image as preview (iOS: notification attachment).
                            val img = runCatching { ShiftImages.bitmap(type) }.getOrNull()
                            if (img != null) {
                                nb.setLargeIcon(img)
                                nb.setStyle(NotificationCompat.BigPictureStyle().bigPicture(img).bigLargeIcon(null as android.graphics.Bitmap?).setSummaryText(body))
                            } else {
                                nb.setStyle(NotificationCompat.BigTextStyle().bigText(body))
                            }
                        }
                }
            }
            b.setColor(safeColor(type.colorHex))
        }
        val n = b.setSmallIcon(R.drawable.ic_stat_shift)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }.onFailure { Log.w(TAG, "post", it) }
    }

    private fun confirmIntent(ctx: Context, date: String, notificationId: Int): PendingIntent {
        val i = Intent(ctx, NotificationActionReceiver::class.java).setAction(ACTION_CONFIRM)
            .putExtra(EXTRA_DATE, date).putExtra("notificationId", notificationId)
        return PendingIntent.getBroadcast(ctx, notificationId, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** "Mo., 06.10.2026 · Frühdienst 2 · 06:30–15:00 Uhr · Pause 30 Min" */
    fun body(shift: PlannedShift, type: ShiftType): String {
        val day = DayKey.date(shift.date)?.let { Fmt.weekdayDate(it) } ?: shift.date
        val parts = mutableListOf(day, type.name, if (type.allDay) type.timeRange else L("%s Uhr", type.timeRange))
        if (type.breakMinutes > 0) parts += L("Pause %d Min", type.breakMinutes)
        return parts.joinToString(" · ")
    }
}
