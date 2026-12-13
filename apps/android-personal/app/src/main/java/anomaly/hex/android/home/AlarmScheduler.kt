package anomaly.hex.android.home

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import anomaly.hex.android.DebugLog

/**
 * Exact alarms are the only way to ring with the phone asleep or the app
 * killed. Android 12+ can withhold the permission; then we fall back to an
 * inexact alarm that still fires, just not to the second.
 */
object AlarmScheduler {
    const val EXTRA_ID = "timer_id"
    const val EXTRA_LABEL = "timer_label"
    const val EXTRA_DUE = "timer_due"

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val manager = context.getSystemService(AlarmManager::class.java) ?: return false
        return manager.canScheduleExactAlarms()
    }

    fun schedule(context: Context, timer: HomeTimer) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context, timer)
        try {
            if (canScheduleExact(context)) {
                manager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    timer.dueAtMillis,
                    pending,
                )
            } else {
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    timer.dueAtMillis,
                    pending,
                )
            }
            DebugLog.log("Home", "armed ${timer.id} for ${timer.dueAtMillis}")
        } catch (error: SecurityException) {
            DebugLog.log("Home", "arm ${timer.id} refused: ${error.message}")
        }
    }

    fun cancel(context: Context, id: Int) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, TimerAlarmReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            id,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pending != null) {
            manager.cancel(pending)
            pending.cancel()
            DebugLog.log("Home", "disarmed $id")
        }
    }

    private fun pendingIntent(context: Context, timer: HomeTimer): PendingIntent {
        val intent = Intent(context, TimerAlarmReceiver::class.java).apply {
            putExtra(EXTRA_ID, timer.id)
            putExtra(EXTRA_LABEL, timer.label)
            putExtra(EXTRA_DUE, timer.dueAtMillis)
        }
        return PendingIntent.getBroadcast(
            context,
            timer.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
