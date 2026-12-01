package ch.rolfwalker.shiftplanner.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import ch.rolfwalker.shiftplanner.ShiftplannerApp
import ch.rolfwalker.shiftplanner.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

/*
 * Home screen widgets (port of ShiftWidget.swift / ShiftplannerWidgetBundle.swift).
 * iOS: one widget kind with the families small, medium, large, extra large (iPad) and three lock screen accessories.
 * Android: one widget per family. The lock screen accessories (rectangular, circular) are own widgets with the
 * "keyguard" category, so Android 16+ can place them on the lock screen (and on the home screen everywhere).
 * The inline accessory has no Android counterpart (the status bar shows the alarm icon instead).
 */

internal enum class WidgetKind { SMALL, MEDIUM, LARGE, EXTRA_LARGE, LOCK_RECT, LOCK_CIRCLE }

// Each kind has its own GlanceAppWidget class: Glance finds the placed widgets of a kind by that class.
class SmallShiftWidget : ShiftWidget(WidgetKind.SMALL)
class MediumShiftWidget : ShiftWidget(WidgetKind.MEDIUM)
class LargeShiftWidget : ShiftWidget(WidgetKind.LARGE)
class MonthShiftWidget : ShiftWidget(WidgetKind.EXTRA_LARGE)
class LockRectShiftWidget : ShiftWidget(WidgetKind.LOCK_RECT)
class LockCircleShiftWidget : ShiftWidget(WidgetKind.LOCK_CIRCLE)

/** Receivers make sure the app's stores are loaded before Glance renders. */
abstract class ShiftWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ShiftplannerApp.ensureInit(context)
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        Widgets.scheduleTick(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetConfStore.remove(context, appWidgetIds)
    }
}

class SmallWidgetReceiver : ShiftWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = SmallShiftWidget() }
class MediumWidgetReceiver : ShiftWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = MediumShiftWidget() }
class LargeWidgetReceiver : ShiftWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = LargeShiftWidget() }
class MonthWidgetReceiver : ShiftWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = MonthShiftWidget() }
class LockRectWidgetReceiver : ShiftWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = LockRectShiftWidget() }
class LockCircleWidgetReceiver : ShiftWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = LockCircleShiftWidget() }

open class ShiftWidget internal constructor(private val kind: WidgetKind) : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        ShiftplannerApp.ensureInit(context)
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val open = Intent(Intent.ACTION_VIEW, Uri.parse("shiftplanner://tab/0"), context, MainActivity::class.java)
        provideContent {
            // Read inside the composition: Widgets.updateAll bumps the tick, Store changes recompose by themselves.
            Widgets.tick.intValue
            val conf = WidgetConfStore.load(context, appWidgetId)
            val snap = WidgetSnapshot.load(conf)
            Box(
                GlanceModifier.fillMaxSize().appWidgetBackground().background(backgroundFor(kind)).cornerRadius(if (kind == WidgetKind.LOCK_CIRCLE) 200.dp else WidgetCorner)
                    .clickable(actionStartActivity(open)),
            ) {
                WidgetContent(kind, snap, conf)
            }
        }
    }
}

object Widgets {
    internal const val ACTION_TICK = "ch.rolfwalker.shiftplanner.widget.TICK"

    /** Bumped on every refresh so running Glance sessions recompose with the current time and settings. */
    internal val tick = mutableIntStateOf(0)
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun all(): List<ShiftWidget> = listOf(SmallShiftWidget(), MediumShiftWidget(), LargeShiftWidget(), MonthShiftWidget(), LockRectShiftWidget(), LockCircleShiftWidget())

    /** Refreshes every placed widget of every kind (called by SyncCoordinator after plan, alarm or setting changes). */
    fun updateAll(context: Context) {
        val ctx = context.applicationContext
        scope.launch { refresh(ctx) }
    }

    internal suspend fun refresh(ctx: Context) {
        ShiftplannerApp.ensureInit(ctx)
        WidgetArt.clear()
        Snapshot.withMutableSnapshot { tick.intValue++ }
        all().forEach { runCatching { it.updateAll(ctx) } }
        runCatching { scheduleNext(ctx) }
    }

    /** (Re)schedules the next refresh without redrawing now. */
    internal fun scheduleTick(context: Context) {
        val ctx = context.applicationContext
        scope.launch { runCatching { ShiftplannerApp.ensureInit(ctx); scheduleNext(ctx) } }
    }

    /**
     * Like the iOS timeline: new state at midnight and at the start and end of the next shifts and when an alarm
     * rings (the capsule disappears). The countdown layout also ticks while counting down, since Android has no
     * self-updating relative date text.
     */
    private suspend fun scheduleNext(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, WidgetTickReceiver::class.java).setAction(ACTION_TICK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val manager = GlanceAppWidgetManager(ctx)
        val placed = all().flatMap { w -> manager.getGlanceIds(w.javaClass).map { w to manager.getAppWidgetId(it) } }
        if (placed.isEmpty()) {
            am.cancel(pi)
            return
        }
        val now = LocalDateTime.now()
        val horizon = now.plusDays(3)
        var next = now.toLocalDate().plusDays(1).atStartOfDay().plusSeconds(1)
        fun consider(t: LocalDateTime?) {
            if (t != null && t.isAfter(now) && t.isBefore(next) && t.isBefore(horizon)) next = t
        }
        for ((widget, appWidgetId) in placed) {
            val conf = WidgetConfStore.load(ctx, appWidgetId)
            val snap = WidgetSnapshot.load(conf.copy(showImages = false), now)
            for (d in snap.days) {
                val s = d.shift ?: continue
                consider(s.start); consider(s.end); consider(s.alarm)
            }
            if (widget is SmallShiftWidget && conf.small == "countdown") {
                val start = snap.upcomingWork?.shift?.start
                if (start != null && start.isAfter(now)) {
                    val left = java.time.Duration.between(now, start).toMinutes()
                    val step = when {
                        left < 60 -> 1L
                        left < 6 * 60 -> 5L
                        else -> 15L
                    }
                    consider(now.plusMinutes(step).withSecond(0).withNano(0).plusSeconds(1))
                }
            }
        }
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        runCatching {
            // RTC (not wakeup): runs as soon as the device is awake; widgets aren't visible while it sleeps.
            if (exact) am.setExact(AlarmManager.RTC, at, pi) else am.set(AlarmManager.RTC, at, pi)
        }.onFailure { am.set(AlarmManager.RTC, at, pi) }
    }
}

/** Midnight / shift start / shift end / alarm tick, time and locale changes, reboot: refresh all widgets. */
class WidgetTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        ShiftplannerApp.ensureInit(ctx)
        val pending = goAsync()
        Widgets.scope.launch {
            try {
                Widgets.refresh(ctx)
            } finally {
                pending.finish()
            }
        }
    }
}
