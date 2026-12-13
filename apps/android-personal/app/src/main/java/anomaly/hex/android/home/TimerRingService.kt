package anomaly.hex.android.home

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import anomaly.hex.android.DebugLog
import anomaly.hex.android.MainActivity
import anomaly.hex.android.R

/**
 * A timer is due. A foreground service plays the alarm ringtone on a loop
 * (a notification sound plays once; a timer should keep ringing) until the
 * person dismisses it.
 */
class TimerRingService : Service() {
    private var ringtone: Ringtone? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val id = intent?.getIntExtra(AlarmScheduler.EXTRA_ID, -1) ?: -1
        val label = intent?.getStringExtra(AlarmScheduler.EXTRA_LABEL).orEmpty()
            .ifBlank { "Timer" }
        if (id <= 0) {
            stopSelf()
            return START_NOT_STICKY
        }

        createChannel()
        val notification = buildNotification(label)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        play()
        DebugLog.log("Home", "ringing $id")
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        ringtone?.stop()
        ringtone = null
        DebugLog.log("Home", "ring stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun play() {
        if (ringtone != null) return
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
            audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            play()
        }
        if (ringtone == null) DebugLog.log("Home", "no ringtone on this device")
    }

    private fun buildNotification(label: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, TimerRingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hex)
            .setContentTitle("Timer")
            .setContentText(label)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(open)
            .addAction(0, "Dismiss", stop)
            .setVibrate(longArrayOf(0, 500, 250, 500, 250, 1_000))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Timers",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Rings when a home timer is due"
                    setSound(null, null) // the ringtone plays, not the channel
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 500, 250, 500, 250, 1_000)
                    setShowBadge(true)
                },
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "hex.timers"
        private const val NOTIFICATION_ID = 42
        private const val ACTION_STOP = "anomaly.hex.android.TIMER_STOP"

        fun ring(context: Context, id: Int, label: String) {
            val intent = Intent(context, TimerRingService::class.java).apply {
                putExtra(AlarmScheduler.EXTRA_ID, id)
                putExtra(AlarmScheduler.EXTRA_LABEL, label)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (error: Exception) {
                DebugLog.log("Home", "ring start failed: ${error.javaClass.simpleName}")
                fallback(context, id, label)
            }
        }

        /** If the service is refused, at least leave a visible notification. */
        private fun fallback(context: Context, id: Int, label: String) {
            val manager = NotificationManagerCompat.from(context)
            val open = PendingIntent.getActivity(
                context,
                id,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_hex)
                .setContentTitle("Timer")
                .setContentText(label)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            try {
                manager.notify(NOTIFICATION_ID, notification)
            } catch (error: SecurityException) {
                DebugLog.log("Home", "fallback notify refused: ${error.message}")
            }
        }
    }
}
