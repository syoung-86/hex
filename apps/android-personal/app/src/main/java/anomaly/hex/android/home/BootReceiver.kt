package anomaly.hex.android.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import anomaly.hex.android.DebugLog

/** After a reboot or an update, re-arm alarms if Home timers is on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        if (!HomeSettings.load(context).configured) return
        DebugLog.log("Home", "boot: restarting timer sync")
        HomeSyncService.start(context)
    }
}
