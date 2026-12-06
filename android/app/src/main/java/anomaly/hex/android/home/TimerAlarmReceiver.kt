package anomaly.hex.android.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import anomaly.hex.android.DebugLog

/** An exact alarm landed: ring, and tell the Pi it fired. */
class TimerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AlarmScheduler.EXTRA_ID, -1)
        if (id <= 0) return
        val label = intent.getStringExtra(AlarmScheduler.EXTRA_LABEL).orEmpty().ifBlank { "Timer" }

        TimerRingService.ring(context, id, label)
        DebugLog.log("Home", "timer $id fired")

        val pending = goAsync()
        Thread {
            try {
                HomeClient.ack(context, id, "fired")
            } finally {
                pending.finish()
            }
        }.start()
    }
}
