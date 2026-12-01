package ch.rolfwalker.shiftplanner.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import ch.rolfwalker.shiftplanner.ShiftplannerApp
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.services.AlarmService
import ch.rolfwalker.shiftplanner.services.LiveShift
import ch.rolfwalker.shiftplanner.services.NotificationService
import ch.rolfwalker.shiftplanner.services.SyncCoordinator

/** A reminder is due: post it (built from the current plan). */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ShiftplannerApp.ensureInit(context)
        NotificationService.post(
            context.applicationContext,
            intent.getStringExtra(NotificationService.EXTRA_DATE) ?: "",
            intent.getStringExtra(NotificationService.EXTRA_KIND) ?: return,
            intent.getIntExtra(NotificationService.EXTRA_LEAD, 0),
        )
    }
}

/** «Wie geplant» in the notification after the shift confirms the day directly. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ShiftplannerApp.ensureInit(context)
        if (intent.action != NotificationService.ACTION_CONFIRM) return
        val date = intent.getStringExtra(NotificationService.EXTRA_DATE) ?: return
        Store.confirmPlanned(date)
        val id = intent.getIntExtra("notificationId", 0)
        NotificationManagerCompat.from(context).cancel(id)
    }
}

/** The wake-up alarm fires (start ringing) or «Stopp» was tapped in the notification. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ShiftplannerApp.ensureInit(context)
        val ctx = context.applicationContext
        when (intent.action) {
            ACTION_STOP -> Ringer.stop(ctx)
            AlarmService.ACTION_FIRE -> {
                val title = intent.getStringExtra(AlarmService.EXTRA_TITLE) ?: ""
                val color = intent.getStringExtra(AlarmService.EXTRA_COLOR) ?: "#FF9500"
                if (!AlarmRingService.start(ctx, title, color)) {
                    // Foreground service not allowed: ring in-process and show the full-screen notification directly.
                    Ringer.start(ctx, title, color)
                    runCatching { NotificationManagerCompat.from(ctx).notify(Ringer.NOTIFICATION_ID, Ringer.notification(ctx, title, color)) }
                }
            }
        }
    }

    companion object {
        const val ACTION_STOP = "ch.rolfwalker.shiftplanner.ALARM_STOP"
    }
}

/** Start, refresh and end of the live shift notification. */
class LiveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ShiftplannerApp.ensureInit(context)
        val spec = LiveShift.Spec.from(intent.extras) ?: return
        LiveShift.handle(context.applicationContext, intent.action, spec)
    }
}

/**
 * Alarms and pending reminders are lost on reboot, app update and force stop, and wall-clock times move with time zone
 * changes: plan everything anew.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, "android.intent.action.QUICKBOOT_POWERON" -> {
                ShiftplannerApp.ensureInit(context)
                SyncCoordinator.run(context.applicationContext)
            }
        }
    }
}
