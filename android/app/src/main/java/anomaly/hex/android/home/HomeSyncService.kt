package anomaly.hex.android.home

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import anomaly.hex.android.DebugLog
import anomaly.hex.android.MainActivity
import anomaly.hex.android.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps the phone's alarms in step with the Pi. OpenCode can create a timer
 * while Hex is closed, so the phone asks for the active list every 30 s and
 * arms an exact alarm for anything new. When a timer leaves the list, its
 * alarm is cancelled.
 */
class HomeSyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    private val scheduled = HashMap<Int, Long>()

    override fun onCreate() {
        super.onCreate()
        createChannel()
        _running.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat(buildNotification(_status.value))
        if (!HomeSettings.load(this).configured) {
            _status.value = "Not set up"
            stopSelf()
            return START_NOT_STICKY
        }
        if (loop == null) {
            loop = scope.launch {
                while (currentCoroutineContext().isActive) {
                    sync()
                    delay(INTERVAL_MS)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        _running.value = false
        DebugLog.log("Home", "sync stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun sync() {
        val config = HomeSettings.load(this)
        if (!config.configured) {
            _status.value = "Not set up"
            return
        }
        when (val result = HomeClient.fetchActive(config)) {
            is HomeClient.Result.Err -> {
                _status.value = result.message
            }

            is HomeClient.Result.Ok -> {
                val active = result.value
                val ids = active.map { it.id }.toHashSet()
                for (id in scheduled.keys.toList()) {
                    if (id !in ids) {
                        AlarmScheduler.cancel(this, id)
                        scheduled.remove(id)
                    }
                }
                for (timer in active) {
                    if (scheduled[timer.id] != timer.dueAtMillis) {
                        AlarmScheduler.schedule(this, timer)
                        scheduled[timer.id] = timer.dueAtMillis
                    }
                }
                _status.value = "Synced ${active.size} at ${clock()}"
                notifyStatus()
            }
        }
    }

    private fun clock(): String =
        SimpleDateFormat("HH:mm", Locale.US).format(Date())

    private fun startForegroundCompat(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun notifyStatus() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(_status.value))
    }

    private fun buildNotification(status: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, HomeSyncService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hex)
            .setContentTitle("Home timers")
            .setContentText(status)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Stop", stop)
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Home sync",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Keeps phone alarms in step with the home service"
                    setShowBadge(false)
                },
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "hex.home"
        private const val NOTIFICATION_ID = 43
        private const val ACTION_STOP = "anomaly.hex.android.HOME_STOP"
        private const val INTERVAL_MS = 30_000L

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        private val _status = MutableStateFlow("Starting")
        val status: StateFlow<String> = _status.asStateFlow()

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, HomeSyncService::class.java),
                )
            } catch (error: Exception) {
                DebugLog.log(
                    "Home",
                    "sync start failed: ${error.javaClass.simpleName}: ${error.message}",
                )
                _status.value = "Start blocked; open Hex"
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HomeSyncService::class.java))
        }
    }
}
