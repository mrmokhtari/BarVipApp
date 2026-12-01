package ir.ebjame.barvip.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import ir.ebjame.barvip.repository

/**
 * بعد از روشن شدن دوبارهٔ گوشی یا آپدیت اپ، اگر راننده دریافت بار را روشن گذاشته بود
 * سرویس را دوباره راه می‌اندازد. اندروید فقط با مجوز «همیشه اجازه بده» (لوکیشن
 * پس‌زمینه) اجازهٔ این کار را می‌دهد.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val session = context.repository.session
        if (!session.trackingWanted || !session.loggedIn.value) return
        if (!Permissions.hasLocation(context) || !Permissions.hasBackgroundLocation(context)) return

        try {
            ContextCompat.startForegroundService(
                context, Intent(context, LocationTrackingService::class.java)
            )
        } catch (e: Exception) {
            Log.w("BarVipBoot", "could not restart tracking", e)
        }
    }
}
