package ch.rolfwalker.shiftplanner.services

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import ch.rolfwalker.shiftplanner.R
import ch.rolfwalker.shiftplanner.ShiftplannerApp
import ch.rolfwalker.shiftplanner.core.AppLanguage
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Lang
import ch.rolfwalker.shiftplanner.core.PlannedShift
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.notify.Channels
import ch.rolfwalker.shiftplanner.notify.LiveReceiver
import ch.rolfwalker.shiftplanner.notify.epochMillis
import ch.rolfwalker.shiftplanner.notify.openAppIntent
import ch.rolfwalker.shiftplanner.notify.safeColor
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Ongoing notification for the running shift – port of LiveActivityService.swift + ShiftLiveActivity.swift.
 *
 * iOS schedules Live Activities to start at the shift start. Android: an exact AlarmManager alarm at the start posts an
 * ongoing notification (Android 16+: promoted "Live Update" with ProgressStyle – status bar chip with the code,
 * prominent on the lock screen); a countdown chronometer shows the remaining time, a progress bar the elapsed part,
 * refreshed every 5 minutes while the screen is on. At the end the notification is removed.
 */
object LiveShift {
    private const val TAG = "LiveShift"
    const val TAG_LIVE = "live"
    private const val PREVIEW_ID = 0
    private const val PREFS = "live_state"
    private const val KEY_SCHEDULED = "scheduled"
    private const val TICK_MS = 5 * 60_000L

    const val ACTION_START = "ch.rolfwalker.shiftplanner.LIVE_START"
    const val ACTION_TICK = "ch.rolfwalker.shiftplanner.LIVE_TICK"
    const val ACTION_STOP = "ch.rolfwalker.shiftplanner.LIVE_STOP"

    /** Display data of one shift (ShiftActivityAttributes). */
    internal data class Spec(
        val date: String, val code: String, val name: String, val colorHex: String,
        val start: Long, val end: Long, val breakMinutes: Int, val typeUuid: String?,
    ) {
        val id: Int get() = if (date == PREVIEW) PREVIEW_ID else (DayKey.date(date)?.toEpochDay()?.toInt() ?: date.hashCode())

        fun toBundle() = Bundle().apply {
            putString("date", date); putString("code", code); putString("name", name); putString("color", colorHex)
            putLong("start", start); putLong("end", end); putInt("break", breakMinutes); putString("type", typeUuid)
        }

        companion object {
            const val PREVIEW = "preview"
            fun from(b: Bundle?): Spec? {
                b ?: return null
                return Spec(b.getString("date") ?: return null, b.getString("code") ?: "", b.getString("name") ?: "",
                    b.getString("color") ?: "#E8A87C", b.getLong("start"), b.getLong("end"), b.getInt("break"), b.getString("type"))
            }
        }
    }

    /** Live notifications can be shown (notifications allowed). */
    val isAvailable: Boolean
        get() = runCatching { NotificationManagerCompat.from(ShiftplannerApp.context).areNotificationsEnabled() }.getOrDefault(false)

    fun sync(context: Context, shifts: List<PlannedShift>) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val before = prefs.getStringSet(KEY_SCHEDULED, emptySet()).orEmpty()

        val planned: List<Spec> = if (!Settings.liveActivities || !isAvailable) emptyList() else {
            val now = System.currentTimeMillis()
            val horizon = now + 36 * 3_600_000L
            shifts.mapNotNull { s ->
                val t = s.type
                if (t.allDay) return@mapNotNull null
                val start = s.start?.epochMillis() ?: return@mapNotNull null
                val end = s.end?.epochMillis() ?: return@mapNotNull null
                if (end <= now || start >= horizon) return@mapNotNull null
                Spec(s.date, t.code, t.name, t.colorHex, start, end, t.breakMinutes, t.uuid)
            }.sortedBy { it.start }.take(3)
        }

        // Cancel alarms and notifications of shifts no longer planned (the preview stays, like on iOS).
        val wanted = planned.map { it.date }.toSet()
        for (date in before) if (date !in wanted) cancelAlarms(ctx, am, date)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        runCatching {
            for (sbn in nm.activeNotifications) {
                if (sbn.tag != TAG_LIVE || sbn.id == PREVIEW_ID) continue
                val match = planned.firstOrNull { it.id == sbn.id }
                if (match == null || match.start > System.currentTimeMillis()) nm.cancel(TAG_LIVE, sbn.id)
            }
        }

        val now = System.currentTimeMillis()
        for (p in planned) {
            runCatching {
                if (p.start <= now) {
                    post(ctx, p, alert = false)
                    scheduleTick(ctx, am, p)
                } else {
                    NotificationService.setExact(ctx, am, p.start, pending(ctx, ACTION_START, p))
                }
                NotificationService.setExact(ctx, am, p.end, pending(ctx, ACTION_STOP, p))
            }.onFailure { Log.w(TAG, "plan ${p.date}", it) }
        }
        prefs.edit().putStringSet(KEY_SCHEDULED, wanted).apply()
    }

    /** Shows the notification immediately (preview/test), with the same defaults as iOS. */
    fun startPreview(context: Context) {
        val ctx = context.applicationContext
        val start = System.currentTimeMillis() - 30 * 60_000L
        // A real type with image, if there is one, makes the preview more telling; otherwise iOS' sample values.
        val t = Store.types.firstOrNull { it.code == "F2" && !it.allDay }
        val spec = Spec(Spec.PREVIEW, t?.code ?: "F2", t?.name ?: L("Frühdienst 2"), t?.colorHex ?: "#E8A87C",
            start, start + 8 * 60 * 60_000L, 30, t?.uuid)
        post(ctx, spec, alert = false)
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            scheduleTick(ctx, am, spec)
            NotificationService.setExact(ctx, am, spec.end, pending(ctx, ACTION_STOP, spec))
        }
    }

    /** Called by [LiveReceiver]. */
    internal fun handle(ctx: Context, action: String?, spec: Spec) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()
        when (action) {
            ACTION_START -> {
                if ((!Settings.liveActivities && spec.date != Spec.PREVIEW) || now >= spec.end) return
                post(ctx, spec, alert = true)
                scheduleTick(ctx, am, spec)
            }
            ACTION_TICK -> {
                if (now >= spec.end) { stop(ctx, am, spec); return }
                val active = runCatching {
                    ctx.getSystemService(NotificationManager::class.java).activeNotifications.any { it.tag == TAG_LIVE && it.id == spec.id }
                }.getOrDefault(true)
                // Dismissed by the user or ended by a sync: don't bring it back.
                if (!active) return
                post(ctx, spec, alert = false)
                scheduleTick(ctx, am, spec)
            }
            ACTION_STOP -> stop(ctx, am, spec)
        }
    }

    private fun stop(ctx: Context, am: AlarmManager, spec: Spec) {
        am.cancel(pending(ctx, ACTION_TICK, spec))
        NotificationManagerCompat.from(ctx).cancel(TAG_LIVE, spec.id)
    }

    private fun scheduleTick(ctx: Context, am: AlarmManager, spec: Spec) {
        val next = System.currentTimeMillis() + TICK_MS
        if (next >= spec.end) return
        // Non-waking: refreshes only while the device is awake (when nobody looks, no update is needed).
        am.set(AlarmManager.RTC, next, pending(ctx, ACTION_TICK, spec))
    }

    private fun cancelAlarms(ctx: Context, am: AlarmManager, date: String) {
        val spec = Spec(date, "", "", "", 0, 0, 0, null)
        for (a in listOf(ACTION_START, ACTION_TICK, ACTION_STOP)) am.cancel(pending(ctx, a, spec))
    }

    private fun pending(ctx: Context, action: String, spec: Spec): PendingIntent {
        val k = when (action) { ACTION_START -> 0; ACTION_TICK -> 1; else -> 2 }
        val i = Intent(ctx, LiveReceiver::class.java).setAction(action).putExtras(spec.toBundle())
        return PendingIntent.getBroadcast(ctx, spec.id * 3 + k, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun time(ms: Long) = Fmt.time(LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()))

    private fun post(ctx: Context, s: Spec, alert: Boolean) {
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
        val now = System.currentTimeMillis()
        val color = safeColor(s.colorHex)
        val range = "${time(s.start)}–${time(s.end)}" + if (Lang.current == AppLanguage.DE) " Uhr" else ""
        val text = if (s.breakMinutes > 0) "$range · ${L("Pause %d Min", s.breakMinutes)}" else range
        val totalMin = ((s.end - s.start) / 60_000L).toInt().coerceAtLeast(1)
        val elapsedMin = ((now - s.start) / 60_000L).toInt().coerceIn(0, totalMin)
        val image = s.typeUuid?.let { Store.type(it) }?.let { runCatching { ShiftImages.bitmap(it) }.getOrNull() }

        val b = NotificationCompat.Builder(ctx, Channels.LIVE)
            .setSmallIcon(R.drawable.ic_stat_shift)
            .setContentTitle("${s.code} · ${s.name}")
            .setContentText(text)
            .setSubText(L("verbleibend"))
            .setLargeIcon(image)
            .setColor(color)
            .setContentIntent(openAppIntent(ctx, 0, 9_000 + (s.id and 0xFFF)))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setGroup("live")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // Remaining time as running countdown (iOS: Text(timerInterval:countsDown:)).
            .setWhen(s.end)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter((s.end - now).coerceAtLeast(1_000))
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(s.code)
            .setStyle(
                NotificationCompat.ProgressStyle()
                    .setProgressSegments(listOf(NotificationCompat.ProgressStyle.Segment(totalMin).setColor(color)))
                    .setProgress(elapsedMin)
                    .setStyledByProgress(true),
            )
        if (alert) b.setTicker(L("Schicht %s beginnt", s.code)) else b.setSilent(true)
        runCatching { NotificationManagerCompat.from(ctx).notify(TAG_LIVE, s.id, b.build()) }.onFailure { Log.w(TAG, "post", it) }
    }
}
