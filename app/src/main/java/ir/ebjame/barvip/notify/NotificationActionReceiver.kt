package ir.ebjame.barvip.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ir.ebjame.barvip.location.LocationTrackingService

/** دکمهٔ «بار گرفتم، دیگه نفرست» در اعلان. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_STOP) {
            LocationTrackingService.stop(context, notifyServer = true)
        }
    }

    companion object {
        const val ACTION_STOP = "ir.ebjame.barvip.STOP_TRACKING"
    }
}
