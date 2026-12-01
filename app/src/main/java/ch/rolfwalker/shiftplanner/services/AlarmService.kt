package ch.rolfwalker.shiftplanner.services

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import android.util.Log
import ch.rolfwalker.shiftplanner.core.AlarmStore
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.PlannedShift
import ch.rolfwalker.shiftplanner.core.ScheduledAlarm
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.notify.openAppIntent
import ch.rolfwalker.shiftplanner.notify.AlarmReceiver
import ch.rolfwalker.shiftplanner.notify.epochMillis
import kotlin.random.Random

/**
 * Sets a wake-up alarm before early shifts automatically (port of AlarmService.swift, AlarmKit on iOS).
 *
 * Android: [AlarmManager.setAlarmClock] – shown in the status bar and on the lock screen like a real alarm, exempt
 * from Doze. When it fires, [AlarmReceiver] starts the ring service, which plays the alarm sound (looping, with
 * vibration, also in silent/Do-not-disturb mode via the alarm stream) and shows the full-screen [AlarmActivity].
 * No Clock app and no extra permission besides USE_EXACT_ALARM are needed.
 *
 * Call on the main thread.
 */
object AlarmService {
    private const val TAG = "AlarmService"
    /** How far ahead alarms are set. */
    private const val HORIZON_DAYS = 14
    private const val PREFS = "alarm_state"
    /** Every alarm id handed to AlarmManager and not yet cancelled (to cancel orphans, e.g. after a swap). */
    private const val KEY_ISSUED = "issued"
    private const val KEY_TEST_ID = "alarmTestID"
    private const val KEY_TEST_UNTIL = "alarmTestUntil"
    private const val KEY_LAST_ERROR = "alarmLastError"

    const val ACTION_FIRE = "ch.rolfwalker.shiftplanner.ALARM_FIRE"
    const val EXTRA_ID = "alarmId"
    const val EXTRA_TITLE = "title"
    const val EXTRA_COLOR = "color"
    const val EXTRA_DAY = "dayKey"

    /** Last error while setting an alarm (for display). */
    var lastError: String?
        get() = Settings.string(KEY_LAST_ERROR)
        set(value) { if (value != Settings.string(KEY_LAST_ERROR)) Settings.set(KEY_LAST_ERROR, value) }

    /** Exact alarms are allowed (always with USE_EXACT_ALARM on Android 13+; on 12 the user can revoke it). */
    fun canSchedule(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() ?: false
    }

    /** Android 14+: the full-screen alarm screen may be switched off by the user. Without it only a heads-up notification rings. */
    fun canUseFullScreen(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        return context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() ?: true
    }

    /** System settings page to allow full-screen alarms (Android 14+), or null. */
    fun fullScreenSettingsIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < 34) return null
        return Intent(SystemSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Wake-up time for a shift, if an alarm should be set for it. */
    fun wakeTime(shift: PlannedShift, now: Long = System.currentTimeMillis()): Long? {
        val t = shift.type
        if (t.allDay) return null
        val startMin = t.startMinutes ?: return null
        if (startMin >= Settings.alarmMaxStartMinutes) return null
        val start = shift.start?.epochMillis() ?: return null
        val fire = start - Settings.alarmLeadMinutes * 60_000L
        if (fire <= now || fire >= now + HORIZON_DAYS * 86_400_000L) return null
        return fire
    }

    /**
     * Matches the alarms with the plan. Unchanged alarms stay; all other alarms of the app, also those no longer in any
     * store (e.g. after a swap), are cancelled. Only the test alarm stays.
     */
    fun sync(context: Context, shifts: List<PlannedShift>) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val stored = AlarmStore.load().associateBy { it.dayKey }
        val enabled = Settings.alarmEnabled && canSchedule(ctx)
        val issued = issued(ctx).toMutableSet()

        val scheduled = ArrayList<ScheduledAlarm>()
        if (enabled) {
            for (shift in shifts) {
                val type = shift.type
                val fire = wakeTime(shift) ?: continue
                val start = type.startTime ?: ""
                val old = stored[shift.date]
                if (old != null && isPending(ctx, old.id) && old.fire == fire && old.code == type.code && old.shiftStart == start) {
                    scheduled += old
                    continue
                }
                val id = newId(issued + scheduled.map { it.id }.toSet())
                try {
                    schedule(ctx, am, id, fire, L("Aufstehen: %s um %s", type.code, Fmt.clock(start)), type.colorHex, shift.date)
                    issued += id
                    scheduled += ScheduledAlarm(id = id, dayKey = shift.date, fire = fire, code = type.code, shiftStart = start)
                } catch (e: Exception) {
                    Log.w(TAG, "schedule", e)
                    lastError = e.localizedMessage ?: e.toString()
                }
            }
        }

        val keep = scheduled.map { it.id }.toSet() + listOfNotNull(testAlarmId(ctx))
        for (id in issued + stored.values.map { it.id }) if (id !in keep) cancel(ctx, am, id)
        saveIssued(ctx, keep)
        if (scheduled.isNotEmpty()) lastError = null
        // Every settings write recomposes observers: only write and bump the revision when something changed.
        if (AlarmStore.load().sortedBy { it.dayKey } != scheduled.sortedBy { it.dayKey }) {
            AlarmStore.save(scheduled)
            bumpRevision()
        }
    }

    /** Test alarm in one minute (to check that alarms ring on this device). */
    fun scheduleTest(context: Context) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        try {
            val issued = issued(ctx)
            val id = newId(issued)
            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.edit().putInt(KEY_TEST_ID, id).putLong(KEY_TEST_UNTIL, System.currentTimeMillis() + 180_000).apply()
            schedule(ctx, am, id, System.currentTimeMillis() + 60_000, L("Testwecker"), "#007AFF", "")
            saveIssued(ctx, issued + id)
        } catch (e: Exception) {
            Log.w(TAG, "test", e)
            lastError = e.localizedMessage ?: e.toString()
        }
    }

    fun cancelAll(context: Context) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        for (id in issued(ctx) + AlarmStore.load().map { it.id }) cancel(ctx, am, id)
        saveIssued(ctx, emptySet())
        AlarmStore.clear()
        bumpRevision()
    }

    /** The alarms set last, sorted by time; alarms that already rang are dropped. */
    fun scheduled(): List<ScheduledAlarm> {
        val now = System.currentTimeMillis()
        return AlarmStore.load().filter { it.fire > now }.sortedBy { it.fire }
    }

    /** Alarm for a given day (if any). */
    fun alarm(dayKey: String): ScheduledAlarm? = scheduled().firstOrNull { it.dayKey == dayKey }

    // ---- internals --------------------------------------------------------------------------------------------

    private fun schedule(ctx: Context, am: AlarmManager, id: Int, fire: Long, title: String, colorHex: String, dayKey: String) {
        // Tapping the alarm in the status bar / clock widget opens the app.
        val show = openAppIntent(ctx, 0, id)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(fire, show), fireIntent(ctx, id, title, colorHex, dayKey, PendingIntent.FLAG_UPDATE_CURRENT)!!)
    }

    private fun fireIntent(ctx: Context, id: Int, title: String?, colorHex: String?, dayKey: String?, flags: Int): PendingIntent? {
        val i = Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_FIRE).putExtra(EXTRA_ID, id)
        if (title != null) i.putExtra(EXTRA_TITLE, title).putExtra(EXTRA_COLOR, colorHex).putExtra(EXTRA_DAY, dayKey)
        return PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_IMMUTABLE or flags)
    }

    private fun isPending(ctx: Context, id: Int) = fireIntent(ctx, id, null, null, null, PendingIntent.FLAG_NO_CREATE) != null

    private fun cancel(ctx: Context, am: AlarmManager, id: Int) {
        val pi = fireIntent(ctx, id, null, null, null, PendingIntent.FLAG_NO_CREATE) ?: return
        am.cancel(pi)
        pi.cancel()
    }

    private fun newId(used: Set<Int>): Int {
        var id: Int
        do { id = Random.nextInt(1_000, Int.MAX_VALUE) } while (id in used)
        return id
    }

    /** The test alarm of the last minutes is not cancelled by a sync. */
    private fun testAlarmId(ctx: Context): Int? {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_TEST_ID) || System.currentTimeMillis() >= prefs.getLong(KEY_TEST_UNTIL, 0)) return null
        return prefs.getInt(KEY_TEST_ID, 0)
    }

    private fun issued(ctx: Context): Set<Int> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_ISSUED, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()

    private fun saveIssued(ctx: Context, ids: Set<Int>) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY_ISSUED, ids.map { it.toString() }.toSet()).apply()

    private fun bumpRevision() = Settings.set(Settings.Key.alarmRevision, Settings.int(Settings.Key.alarmRevision) + 1)
}
