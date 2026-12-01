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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import ir.ebjame.barvip.data.Plan
import ir.ebjame.barvip.data.Repository
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.ui.BarTopBar
import ir.ebjame.barvip.ui.ErrorBox
import ir.ebjame.barvip.ui.LoadingBox
import ir.ebjame.barvip.ui.openPayment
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
)

class PlansViewModel(private val repo: Repository) : ViewModel() {
    val ui = MutableStateFlow(PlansUi())

    init { load() }

    fun load() {
        ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            repo.plans()
                .onSuccess { p -> ui.update { it.copy(loading = false, plans = p) } }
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
}

@Composable
fun PlansScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val vm: PlansViewModel = viewModel(factory = viewModelFactory { initializer { PlansViewModel(context.repository) } })
    val s by vm.ui.collectAsStateWithLifecycle()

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
                        "بعد از پرداخت در درگاه بانک، خودکار به اپ برمی‌گردید و اشتراک‌تان تمدید می‌شود.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                s.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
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
                            Button(onClick = { vm.pay(p) { url -> context.openPayment(url) } }, enabled = s.paying == null) {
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
