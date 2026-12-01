package ch.rolfwalker.shiftplanner.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Lang
import ch.rolfwalker.shiftplanner.core.AppLanguage
import ch.rolfwalker.shiftplanner.ui.MainActivity
import java.time.LocalDateTime
import java.time.ZoneId

/** Notification channels (iOS has none; each kind of notification gets its own so the user can tune them). */
object Channels {
    /** Day-before and before-start reminders (iOS: time-sensitive). */
    const val REMINDERS = "reminders"
    /** "Shift ended – confirm your times" after the shift. */
    const val TIME = "timeEntry"
    /** Ringing wake-up alarm (full screen). Silent channel: the ring service plays the alarm sound itself. */
    const val ALARM = "alarm"
    /** Ongoing notification of the running shift (Live Activity on iOS). */
    const val LIVE = "liveShift"

    fun create(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(listOf(
            NotificationChannel(REMINDERS, L("Erinnerungen"), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(TIME, L("Zeiterfassung"), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(ALARM, L("Wecker"), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false) // the ring service vibrates
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel(LIVE, tr("Laufende Schicht", "Current shift"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            },
        ))
    }
}

/** Texts that the iOS app doesn't have (Android-only UI), translated locally. */
internal fun tr(de: String, en: String): String = if (Lang.current == AppLanguage.EN) en else de

internal fun LocalDateTime.epochMillis(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

internal fun safeColor(hex: String, fallback: Int = Color.parseColor("#FF9500")): Int =
    runCatching { Color.parseColor(if (hex.startsWith("#")) hex else "#$hex") }.getOrDefault(fallback)

/** Opens the app on a tab (shiftplanner://tab/<index>, handled by MainActivity). */
internal fun openAppIntent(context: Context, tab: Int = 0, requestCode: Int = 0): PendingIntent {
    val i = Intent(Intent.ACTION_VIEW, Uri.parse("shiftplanner://tab/$tab"), context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    return PendingIntent.getActivity(context, requestCode, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}
