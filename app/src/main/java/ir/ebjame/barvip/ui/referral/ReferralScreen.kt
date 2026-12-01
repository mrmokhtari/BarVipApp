package ir.ebjame.barvip.ui.referral

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import ir.ebjame.barvip.data.Referrals
import ir.ebjame.barvip.data.Repository
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.ui.BarTopBar
import ir.ebjame.barvip.ui.ErrorBox
import ir.ebjame.barvip.ui.LoadingBox
import ir.ebjame.barvip.util.fa
import ir.ebjame.barvip.util.toman
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReferralUi(val loading: Boolean = true, val data: Referrals? = null, val error: String? = null)

class ReferralViewModel(private val repo: Repository) : ViewModel() {
    val ui = MutableStateFlow(ReferralUi())
    init { load() }
    fun load() {
        ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            repo.referrals()
                .onSuccess { r -> ui.update { it.copy(loading = false, data = r) } }
                .onFailure { e -> ui.update { it.copy(loading = false, error = e.toAppError().message) } }
        }
    }
}

@Composable
fun ReferralScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val vm: ReferralViewModel = viewModel(factory = viewModelFactory { initializer { ReferralViewModel(context.repository) } })
    val s by vm.ui.collectAsStateWithLifecycle()

    fun share(link: String) {
        val text = "با ربات «اعلام بار ویژه» بارهای اطرافت را بر اساس نوع وسیله، فوری بگیر. ۳ روز رایگان:\n$link"
        context.startActivity(
            Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "ارسال لینک دعوت")
        )
    }

    Scaffold(topBar = { BarTopBar("دعوت دوستان", onBack = onBack) }) { pad ->
        val d = s.data
        when {
            s.loading -> LoadingBox(Modifier.padding(pad))
            d == null -> ErrorBox(s.error ?: "خطا", vm::load, Modifier.padding(pad))
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(commissionText(d), fontWeight = FontWeight.Medium)
                            Text("تعداد دعوت‌شده‌ها: ${d.invitedCount.fa()}", fontWeight = FontWeight.Bold)
                            Text("مجموع پورسانت: ${d.totalProfit.toman()}", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // یکی از لینک‌ها ممکن است رشتهٔ خالی باشد: پنهان
                        d.inviteLinkBale?.takeIf { it.isNotBlank() }?.let {
                            OutlinedButton(onClick = { share(it) }) { Text("اشتراک‌گذاری لینک بله") }
                        }
                        d.inviteLinkTelegram?.takeIf { it.isNotBlank() }?.let {
                            OutlinedButton(onClick = { share(it) }) { Text("اشتراک‌گذاری لینک تلگرام") }
                        }
                    }
                }
                if (d.items.isNotEmpty()) item { Text("زیرمجموعه‌ها", style = MaterialTheme.typography.titleMedium) }
                items(d.items) { r ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(r.name ?: "بدون نام", fontWeight = FontWeight.Medium)
                        Text(
                            "شارژ: ${r.charge.toman()} · پورسانت: ${r.profit.toman()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider(Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }
}

/** متن پورسانت فقط از عددهای سرور ساخته می‌شود (هیچ درصدی در اپ ثابت نیست). */
private fun commissionText(d: Referrals): String {
    val first = d.firstChargePercent
    val each = d.chargePercent
    return when {
        each == null -> "از شارژ دوستانی که دعوت می‌کنید پورسانت می‌گیرید."
        first != null && (d.isPresenter || first != each) ->
            "${first.fa()}٪ از اولین شارژ و ${each.fa()}٪ از هر شارژ بعدی دوستانی که دعوت می‌کنید"
        else -> "${each.fa()}٪ از هر شارژ دوستانی که دعوت می‌کنید"
    }
}
