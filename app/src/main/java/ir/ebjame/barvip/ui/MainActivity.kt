package ir.ebjame.barvip.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import kotlinx.coroutines.flow.MutableStateFlow
import ir.ebjame.barvip.notify.Notifications
import ir.ebjame.barvip.ui.theme.BarVipTheme

/** رویدادهایی که از بیرون (اعلان یا برگشت از درگاه) به اپ می‌رسند. */
sealed interface ExternalEvent {
    data object OpenCargos : ExternalEvent
    data object OpenVehicle : ExternalEvent
    data object OpenSupport : ExternalEvent
    data object OpenNews : ExternalEvent
    data class PaymentReturned(val ok: Boolean) : ExternalEvent
}

/** آیا UI اپ الان روی صفحه است؟ (سرویس پس‌زمینه برای تصمیم بین دیالوگ و اعلان) */
object AppVisibility {
    @Volatile var foreground: Boolean = false
}

class MainActivity : ComponentActivity() {

    private val events = MutableStateFlow<ExternalEvent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // بعضی گوشی‌ها (MIUI، One UI) رنگ‌ها را خودشان تیره می‌کنند و متن ناخوانا می‌شود
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.decorView.isForceDarkAllowed = false
        handleIntent(intent)
        setContent {
            BarVipTheme {
                AppNav(events = events, consume = { events.value = null })
            }
        }
    }

    override fun onStart() { super.onStart(); AppVisibility.foreground = true }
    override fun onStop() { AppVisibility.foreground = false; super.onStop() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val data = intent.data
        when {
            data?.scheme == "barvip" && data.host == "payment" -> {
                val status = data.getQueryParameter("status")
                events.value = ExternalEvent.PaymentReturned(status == "ok" || status == "success")
            }
            intent.getStringExtra(Notifications.EXTRA_OPEN) == Notifications.OPEN_CARGOS ->
                events.value = ExternalEvent.OpenCargos
            intent.getStringExtra(Notifications.EXTRA_OPEN) == Notifications.OPEN_VEHICLE ->
                events.value = ExternalEvent.OpenVehicle
            intent.getStringExtra(Notifications.EXTRA_OPEN) == Notifications.OPEN_SUPPORT ->
                events.value = ExternalEvent.OpenSupport
            intent.getStringExtra(Notifications.EXTRA_OPEN) == Notifications.OPEN_NEWS ->
                events.value = ExternalEvent.OpenNews
        }
        // تا با چرخش صفحه دوباره اجرا نشود
        intent.removeExtra(Notifications.EXTRA_OPEN)
        intent.data = null
    }
}
