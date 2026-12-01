package ir.ebjame.barvip.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import kotlinx.coroutines.flow.MutableStateFlow
import ir.ebjame.barvip.notify.Notifications
import ir.ebjame.barvip.ui.theme.BarVipTheme

/** رویدادهایی که از بیرون (اعلان یا برگشت از درگاه) به اپ می‌رسند. */
sealed interface ExternalEvent {
    data object OpenCargos : ExternalEvent
    data class PaymentReturned(val ok: Boolean) : ExternalEvent
}

class MainActivity : ComponentActivity() {

    private val events = MutableStateFlow<ExternalEvent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            BarVipTheme {
                AppNav(events = events, consume = { events.value = null })
            }
        }
    }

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
        }
        // تا با چرخش صفحه دوباره اجرا نشود
        intent.removeExtra(Notifications.EXTRA_OPEN)
        intent.data = null
    }
}
