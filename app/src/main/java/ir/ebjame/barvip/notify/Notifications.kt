package ir.ebjame.barvip.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ir.ebjame.barvip.R
import ir.ebjame.barvip.data.TrackingInfo
import ir.ebjame.barvip.ui.MainActivity
import ir.ebjame.barvip.util.fa

object Notifications {
    const val CHANNEL_TRACKING = "tracking"
    const val CHANNEL_NEW_CARGO = "new_cargo"
    const val CHANNEL_SUPPORT = "support"
    const val CHANNEL_NEWS = "news"
    const val ID_TRACKING = 1001
    const val ID_NEW_CARGO = 1002
    const val ID_NEED_VEHICLE = 1003
    const val ID_FORCE_UPDATE = 1004
    const val ID_SESSION_REPLACED = 1005
    const val ID_SUPPORT_REPLY = 1006
    const val ID_NEWS = 1007

    const val EXTRA_OPEN = "open"
    const val OPEN_CARGOS = "cargos"
    const val OPEN_VEHICLE = "vehicle"
    const val OPEN_SUPPORT = "support"
    const val OPEN_NEWS = "news"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TRACKING,
                context.getString(R.string.channel_tracking),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.channel_tracking_desc)
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_NEW_CARGO,
                context.getString(R.string.channel_new_cargo),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = context.getString(R.string.channel_new_cargo_desc) }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SUPPORT,
                context.getString(R.string.channel_support),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = context.getString(R.string.channel_support_desc) }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_NEWS,
                context.getString(R.string.channel_news),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.channel_news_desc) }
        )
    }

    private fun openCargosIntent(context: Context, requestCode: Int): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN, OPEN_CARGOS)
        }
        return PendingIntent.getActivity(
            context, requestCode, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(context, 0, i, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun stopIntent(context: Context): PendingIntent {
        val i = Intent(context, NotificationActionReceiver::class.java)
            .setAction(NotificationActionReceiver.ACTION_STOP)
        return PendingIntent.getBroadcast(context, 2, i, PendingIntent.FLAG_IMMUTABLE)
    }

    /** اعلان دائمی سرویس: تعداد بارهای اطراف + دکمهٔ «مشاهدهٔ بارها» و «بار گرفتم». */
    fun tracking(context: Context, info: TrackingInfo): Notification {
        val text = when {
            info.waitingForGps && info.nearbyCount == null -> "در حال پیدا کردن موقعیت شما…"
            info.nearbyCount == null -> "در حال گرفتن تعداد بارها…"
            info.nearbyCount == 0 -> "فعلاً باری در اطراف شما نیست"
            else -> "${info.nearbyCount.fa()} بار در اطراف شما" +
                    (info.destCount?.let { "، ${it.fa()} به مقصد شما" } ?: if (info.newCount > 0) " (${info.newCount.fa()} جدید)" else "")
        }
        val sub = if (!info.subscriptionActive) "اشتراک تمام شده؛ برای دیدن شمارهٔ صاحب بار شارژ کنید" else null

        return NotificationCompat.Builder(context, CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_truck)
            .setContentTitle("دریافت بار روشن است")
            .setContentText(text)
            .setSubText(sub)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(if ((info.nearbyCount ?: 0) > 0) openCargosIntent(context, 1) else openAppIntent(context))
            .addAction(0, "مشاهدهٔ بارها", openCargosIntent(context, 3))
            .addAction(0, "بار گرفتم، دیگه نفرست", stopIntent(context))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** اعلان صدادار وقتی بار تازه‌ای در اطراف اعلام شد. */
    @SuppressLint("MissingPermission") // با canPost بررسی می‌شود
    fun showNewCargo(context: Context, newCount: Int, nearbyCount: Int, toDestination: Boolean = false) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_NEW_CARGO)
            .setSmallIcon(R.drawable.ic_truck)
            .setContentTitle(if (toDestination) "🎯 ${newCount.fa()} بار جدید به مقصد شما" else "${newCount.fa()} بار جدید نزدیک شما")
            .setContentText(
                if (toDestination) "در مجموع ${nearbyCount.fa()} بار از اطراف شما به مقصدهای انتخابی‌تان. برای دیدن بزنید."
                else "در مجموع ${nearbyCount.fa()} بار در ۱۰۰ کیلومتری شما. برای دیدن بزنید."
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openCargosIntent(context, 4))
            .build()
        NotificationManagerCompat.from(context).notify(ID_NEW_CARGO, n)
    }

    /** 409 no_vehicle: لمس اعلان صفحهٔ انتخاب وسیله را باز می‌کند. */
    @SuppressLint("MissingPermission") // با canPost بررسی می‌شود
    fun showNeedVehicle(context: Context) {
        if (!canPost(context)) return
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN, OPEN_VEHICLE)
        }
        val pi = PendingIntent.getActivity(context, 5, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL_NEW_CARGO)
            .setSmallIcon(R.drawable.ic_truck)
            .setContentTitle("نوع وسیله انتخاب نشده")
            .setContentText("دریافت بار متوقف شد. برای انتخاب نوع وسیله بزنید.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        NotificationManagerCompat.from(context).notify(ID_NEED_VEHICLE, n)
    }

    /** به‌روزرسانی اجباری: دریافت بار متوقف شد تا راننده بی‌خبر نماند. */
    @SuppressLint("MissingPermission") // با canPost بررسی می‌شود
    fun showForceUpdate(context: Context) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_NEW_CARGO)
            .setSmallIcon(R.drawable.ic_truck)
            .setContentTitle("اپ را به‌روز کنید")
            .setContentText("دریافت بار متوقف شد. برای ادامه، نسخهٔ جدید اعلام بار ویژه را نصب کنید.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        NotificationManagerCompat.from(context).notify(ID_FORCE_UPDATE, n)
    }

    /** session_replaced در پس‌زمینه: پیام سرور در یک اعلان معمولی؛ لمسش اپ (صفحهٔ ورود) را باز می‌کند. */
    @SuppressLint("MissingPermission") // با canPost بررسی می‌شود
    fun showSessionReplaced(context: Context, message: String) {
        NotificationManagerCompat.from(context).cancel(ID_TRACKING)
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_NEW_CARGO)
            .setSmallIcon(R.drawable.ic_truck)
            .setContentTitle("از حساب خارج شدید")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        NotificationManagerCompat.from(context).notify(ID_SESSION_REPLACED, n)
    }

    /** «📩 پاسخ پشتیبانی رسید» در کانال جدای «پشتیبانی»؛ لمسش صفحهٔ پشتیبانی را باز می‌کند. */
    @SuppressLint("MissingPermission") // با canPost بررسی می‌شود
    fun showSupportReply(context: Context) {
        if (!canPost(context)) return
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN, OPEN_SUPPORT)
        }
        val pi = PendingIntent.getActivity(context, 6, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL_SUPPORT)
            .setSmallIcon(R.drawable.ic_truck)
            .setContentTitle("📩 پاسخ پشتیبانی رسید")
            .setContentText("برای دیدن پاسخ بزنید.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        NotificationManagerCompat.from(context).notify(ID_SUPPORT_REPLY, n)
    }

    /** اطلاعیهٔ تازهٔ «اعلام بار ویژه» (از روی news_last_id پاسخ location). */
    @SuppressLint("MissingPermission") // با canPost بررسی می‌شود
    fun showNews(context: Context) {
        if (!canPost(context)) return
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN, OPEN_NEWS)
        }
        val pi = PendingIntent.getActivity(context, 7, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL_NEWS)
            .setSmallIcon(R.drawable.ic_truck)
            .setContentTitle("📢 اطلاعیهٔ تازه")
            .setContentText("اطلاعیهٔ جدیدی از اعلام بار ویژه آمده؛ برای دیدن بزنید.")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        NotificationManagerCompat.from(context).notify(ID_NEWS, n)
    }

    fun cancelNewCargo(context: Context) =
        NotificationManagerCompat.from(context).cancel(ID_NEW_CARGO)

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
}
