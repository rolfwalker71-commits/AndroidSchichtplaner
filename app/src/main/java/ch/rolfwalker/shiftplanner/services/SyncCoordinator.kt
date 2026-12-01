package ch.rolfwalker.shiftplanner.services

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.widget.Widgets

/**
 * Distributes plan changes to notifications, calendar, live notification, alarms and widgets (SyncCoordinator.swift).
 * Called by [Store.onChange] (debounced), on app resume, after settings changes and by the boot/time-change receiver.
 * New side effects are hooked in here so every surface shows the same state (one shift per day, [Store.current]).
 *
 * Runs on the main thread (the Store is read there); callers on other threads are re-posted. Each step is isolated:
 * an exception in one does not stop the others. Calendar I/O runs on its own background thread (see [CalendarSync]).
 */
object SyncCoordinator {
    private const val TAG = "SyncCoordinator"
    private val main = Handler(Looper.getMainLooper())

    fun run(context: Context) {
        val ctx = context.applicationContext
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { run(ctx) }
            return
        }
        val shifts = runCatching { Store.current }.getOrElse { Log.e(TAG, "store", it); return }
        step("notifications") { NotificationService.reschedule(ctx, shifts) }
        step("calendar") { if (Settings.calendarSync) CalendarSync.sync(ctx, shifts) }
        step("live") { LiveShift.sync(ctx, shifts) }
        // Alarms before widgets, so widgets show the new alarm time.
        step("alarms") { AlarmService.sync(ctx, shifts) }
        step("widgets") { Widgets.updateAll(ctx) }
    }

    private inline fun step(name: String, block: () -> Unit) {
        try { block() } catch (e: Throwable) { Log.e(TAG, "$name failed", e) }
    }
}
