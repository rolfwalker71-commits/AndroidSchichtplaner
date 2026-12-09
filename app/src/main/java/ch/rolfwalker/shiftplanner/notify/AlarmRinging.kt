package ch.rolfwalker.shiftplanner.notify

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import ch.rolfwalker.shiftplanner.R
import ch.rolfwalker.shiftplanner.ShiftplannerApp
import ch.rolfwalker.shiftplanner.services.AlarmService

/**
 * Plays the ringing alarm: default alarm sound looping on the alarm stream (rings in silent and Do-not-disturb mode like
 * AlarmKit), vibration, wake lock. Stops after [MAX_RING_MS] at the latest.
 */
object Ringer {
    private const val TAG = "Ringer"
    const val NOTIFICATION_ID = 7_301
    /** Like the iOS Clock: an unanswered alarm stops after 15 minutes. */
    private const val MAX_RING_MS = 15 * 60_000L

    /** Title of the ringing alarm, null when silent. Observed by [AlarmActivity]. */
    var ringing by mutableStateOf<String?>(null)
        private set
    var color by mutableStateOf("#FF9500")
        private set

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val main = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stop(ShiftplannerApp.context) }

    fun start(ctx: Context, title: String, colorHex: String) {
        main.post {
            stopSound()
            ringing = title
            color = colorHex
            runCatching {
                wakeLock = ctx.getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "shiftplanner:alarm")?.apply { acquire(MAX_RING_MS + 5_000) }
            }
            playSound(ctx)
            vibrate(ctx)
            main.removeCallbacks(timeout)
            main.postDelayed(timeout, MAX_RING_MS)
        }
    }

    fun stop(ctx: Context) {
        main.post {
            main.removeCallbacks(timeout)
            stopSound()
            ringing = null
            NotificationManagerCompat.from(ctx).cancel(NOTIFICATION_ID)
            runCatching { ctx.stopService(Intent(ctx, AlarmRingService::class.java)) }
        }
    }

    private fun playSound(ctx: Context) {
        val uri = RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(ctx, uri)
                isLooping = true
                prepare()
                start()
            }
        }.onFailure { Log.w(TAG, "sound", it) }.getOrNull()
        if (player == null) {
            // Fallback: the bundled default notification tone.
            player = runCatching {
                MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                    isLooping = true
                    prepare()
                    start()
                }
            }.getOrNull()
        }
    }

    private fun vibrate(ctx: Context) {
        val v = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)
        vibrator = v ?: return
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 1)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            else @Suppress("DEPRECATION") v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    private fun stopSound() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { vibrator?.cancel() }
        vibrator = null
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    /** Alarm notification: full screen on the lock screen, heads-up with «Stopp» while the phone is in use. */
    fun notification(ctx: Context, title: String, colorHex: String): Notification {
        val full = PendingIntent.getActivity(ctx, NOTIFICATION_ID, Intent(ctx, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getBroadcast(ctx, NOTIFICATION_ID, Intent(ctx, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(ctx, Channels.ALARM)
            .setSmallIcon(R.drawable.ic_stat_shift)
            .setContentTitle(title)
            .setContentText(stopHint())
            .setColor(safeColor(colorHex))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setGroup("alarm") // own group: never bundled with other notifications, Stop stays visible
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .setOngoing(true)
            .setAutoCancel(false)
            .addAction(0, stopLabel(), stop)
            // Android 14+ lets the user swipe away ongoing notifications: that must silence the alarm too.
            .setDeleteIntent(stop)
            .build()
    }

    private fun stopHint() = tr("Tippe auf «Stopp», um den Wecker auszuschalten.", "Tap “Stop” to turn off the alarm.")
}

internal fun stopLabel() = tr("Stopp", "Stop")

/**
 * Foreground service while the alarm rings: keeps the process alive and the notification up even if the app was
 * swiped away. Started by [AlarmReceiver] from the exact alarm (allowed from the background).
 */
class AlarmRingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ShiftplannerApp.ensureInit(this)
        val title = intent?.getStringExtra(AlarmService.EXTRA_TITLE) ?: Ringer.ringing ?: ""
        val color = intent?.getStringExtra(AlarmService.EXTRA_COLOR) ?: "#FF9500"
        val n = Ringer.notification(this, title, color)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        runCatching { ServiceCompat.startForeground(this, Ringer.NOTIFICATION_ID, n, type) }
            .onFailure { NotificationManagerCompat.from(this).runCatching { notify(Ringer.NOTIFICATION_ID, n) } }
        if (intent?.getBooleanExtra(EXTRA_RING, false) == true) Ringer.start(this, title, color)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Ringer.stop(this)
        stopSelf()
    }

    override fun onDestroy() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RING = "ring"

        fun start(ctx: Context, title: String, colorHex: String): Boolean = runCatching {
            ContextCompat.startForegroundService(ctx, Intent(ctx, AlarmRingService::class.java)
                .putExtra(AlarmService.EXTRA_TITLE, title).putExtra(AlarmService.EXTRA_COLOR, colorHex).putExtra(EXTRA_RING, true))
        }.onFailure { Log.w("AlarmRingService", "start", it) }.isSuccess
    }
}
