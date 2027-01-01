package ir.ebjame.barvip.ui.plans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.ebjame.barvip.billing.CheckoutResult
import ir.ebjame.barvip.billing.StoreCheckout
import ir.ebjame.barvip.billing.StoreProvider
import ir.ebjame.barvip.data.Plan
import ir.ebjame.barvip.data.Repository
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.BuildConfig
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.ui.BarTopBar
import ir.ebjame.barvip.ui.ErrorBox
import ir.ebjame.barvip.ui.LoadingBox
import ir.ebjame.barvip.ui.findActivity
import ir.ebjame.barvip.ui.openPayment
import ir.ebjame.barvip.util.daysLeft
import ir.ebjame.barvip.util.fa
import ir.ebjame.barvip.util.faDigits
import ir.ebjame.barvip.util.toman
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlansUi(
    val loading: Boolean = true,
    val plans: List<Plan> = emptyList(),
    val paying: String? = null,
    val error: String? = null,
    /** نتیجهٔ خرید از بازار برای دیالوگ */
    val storeResult: CheckoutResult? = null,
)

class PlansViewModel(private val repo: Repository) : ViewModel() {
    /** نسخهٔ بازار: پلن بدون bazaar_sku قابل خرید نیست و نشان داده نمی‌شود (لینک بیرونی ممنوع). */
    private val storeBuild = BuildConfig.STORE != "site"

    val ui = MutableStateFlow(PlansUi())

    init { load() }

    fun load() {
        ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            repo.plans()
                .onSuccess { p ->
                    val list = if (storeBuild) p.filter { !it.bazaarSku.isNullOrBlank() } else p
                    ui.update { it.copy(loading = false, plans = list) }
                }
                .onFailure { e -> ui.update { it.copy(loading = false, error = e.toAppError().message) } }
        }
    }

    fun pay(plan: Plan, open: (String) -> Unit) {
        ui.update { it.copy(paying = plan.id, error = null) }
        viewModelScope.launch {
            repo.createPayment(plan.id)
                .onSuccess { r -> ui.update { it.copy(paying = null) }; open(r.payUrl) }
                .onFailure { e -> ui.update { it.copy(paying = null, error = e.toAppError().message) } }
        }
    }

    fun buyInStore(plan: Plan, checkout: StoreCheckout) {
        ui.update { it.copy(paying = plan.id, error = null) }
        viewModelScope.launch {
            val r = checkout.buy(plan.id)
            ui.update {
                when (r) {
                    CheckoutResult.Canceled -> it.copy(paying = null)
                    is CheckoutResult.Failed -> it.copy(paying = null, error = r.message)
                    else -> it.copy(paying = null, storeResult = r)
                }
            }
        }
    }

    fun closeStoreResult() = ui.update { it.copy(storeResult = null) }
}

@Composable
fun PlansScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val vm: PlansViewModel = viewModel(factory = viewModelFactory { initializer { PlansViewModel(context.repository) } })
    val s by vm.ui.collectAsStateWithLifecycle()
    val checkout = remember {
        context.findActivity()?.let(StoreProvider::client)?.let { StoreCheckout(it, context.repository.storeBackend) }
    }
    val store = BuildConfig.STORE != "site"

    s.storeResult?.let { r -> StoreResultDialog(r, vm::closeStoreResult) }

    Scaffold(topBar = { BarTopBar("شارژ اشتراک", onBack = onBack) }) { pad ->
        when {
            s.loading -> LoadingBox(Modifier.padding(pad))
            s.plans.isEmpty() && s.error != null -> ErrorBox(s.error!!, vm::load, Modifier.padding(pad))
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        if (store) "پرداخت از طریق «بازار» انجام می‌شود و بلافاصله بعد از آن اشتراک‌تان تمدید می‌شود."
                        else "بعد از پرداخت در درگاه بانک، خودکار به اپ برمی‌گردید و اشتراک‌تان تمدید می‌شود.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                s.error?.let { item { Text(it.faDigits(), color = MaterialTheme.colorScheme.error) } }
                if (s.plans.isEmpty()) item {
                    Text("فعلاً پلنی برای خرید در این نسخه تعریف نشده است.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(s.plans, key = { it.id }) { p ->
                    Card(elevation = CardDefaults.cardElevation(2.dp)) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.title.faDigits(), fontWeight = FontWeight.Bold)
                                Text("${p.days.fa()} روز · ${p.priceToman.toman()}")
                                p.description?.let {
                                    Text(it.faDigits(), style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Button(
                                onClick = {
                                    if (store) checkout?.let { vm.buyInStore(p, it) }
                                    else vm.pay(p) { url -> context.openPayment(url) }
                                },
                                enabled = s.paying == null && (!store || checkout != null || BuildConfig.DEMO_MODE),
                            ) {
                                if (s.paying == p.id) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                else Text("پرداخت")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreResultDialog(r: CheckoutResult, onClose: () -> Unit) {
    val (title, text) = when (r) {
        is CheckoutResult.Applied ->
            if (!r.appliedToMe) "خرید ثبت شد" to "این خرید قبلاً از حساب دیگری شروع شده بود و برای همان حساب ثبت شد."
            else "اشتراک تمدید شد" to (r.expiresAt?.let { "اشتراک شما فعال است: ${daysLeft(it).fa()} روز مانده." } ?: "اشتراک شما فعال شد.")
        CheckoutResult.VerifyPending -> "پرداخت در حال بررسی است" to
            "پرداخت در بازار انجام شد ولی هنوز به سرور ما نرسیده. با اتصال دوباره به اینترنت خودکار ثبت می‌شود؛ نیازی به پرداخت دوباره نیست."
        else -> return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onClose) { Text("باشه") } },
    )
}
