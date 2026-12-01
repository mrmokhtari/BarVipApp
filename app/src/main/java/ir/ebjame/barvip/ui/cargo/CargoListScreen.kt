package ir.ebjame.barvip.ui.cargo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.ebjame.barvip.data.Cargo
import ir.ebjame.barvip.data.Repository
import ir.ebjame.barvip.data.TrackingState
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.notify.Notifications
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.ui.BarTopBar
import ir.ebjame.barvip.ui.ErrorBox
import ir.ebjame.barvip.ui.LoadingBox
import ir.ebjame.barvip.ui.dial
import ir.ebjame.barvip.ui.theme.Amber
import ir.ebjame.barvip.util.fa
import ir.ebjame.barvip.util.faDigits
import ir.ebjame.barvip.util.timeAgo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class CargoUi(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val items: List<Cargo> = emptyList(),
    val total: Int = 0,
    val subscriptionActive: Boolean = true,
    val error: String? = null,
    val noLocation: Boolean = false,
)

class CargoViewModel(private val repo: Repository) : ViewModel() {
    val ui = MutableStateFlow(CargoUi())

    init { load(first = true) }

    fun load(first: Boolean = false) {
        val t = TrackingState.state.value
        val loc = if (t.lat != null && t.lon != null) t.lat to t.lon else repo.session.lastLocation()
        if (loc == null) { ui.update { it.copy(loading = false, refreshing = false, noLocation = true) }; return }

        ui.update { if (first) it.copy(loading = true, error = null) else it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            repo.cargos(loc.first, loc.second)
                .onSuccess { r ->
                    TrackingState.update { it.copy(newCount = 0, nearbyCount = r.total) }
                    ui.update {
                        it.copy(
                            loading = false, refreshing = false, noLocation = false,
                            items = r.items, total = r.total, subscriptionActive = r.subscriptionActive,
                        )
                    }
                }
                .onFailure { e ->
                    ui.update { it.copy(loading = false, refreshing = false, error = e.toAppError().message) }
                }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CargoListScreen(onBack: () -> Unit, onOpenPlans: () -> Unit) {
    val context = LocalContext.current
    val vm: CargoViewModel = viewModel(factory = viewModelFactory { initializer { CargoViewModel(context.repository) } })
    val s by vm.ui.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { Notifications.cancelNewCargo(context) }

    Scaffold(
        topBar = {
            BarTopBar(
                title = if (s.loading) "بارهای اطراف" else "بارهای اطراف (${s.total.fa()})",
                onBack = onBack,
                actions = { IconButton(onClick = { vm.load() }) { Icon(Icons.Filled.Refresh, "تازه کردن") } },
            )
        },
    ) { pad ->
        when {
            s.loading -> LoadingBox(Modifier.padding(pad))
            s.noLocation -> ErrorBox(
                "هنوز موقعیت شما مشخص نیست. دریافت بار را روشن کنید و چند لحظه صبر کنید.",
                onRetry = { vm.load(first = true) }, modifier = Modifier.padding(pad),
            )
            s.error != null && s.items.isEmpty() -> ErrorBox(s.error!!, { vm.load(first = true) }, Modifier.padding(pad))
            else -> PullToRefreshBox(
                isRefreshing = s.refreshing,
                onRefresh = { vm.load() },
                modifier = Modifier.fillMaxSize().padding(pad),
            ) {
                LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (!s.subscriptionActive) item {
                        Card(colors = CardDefaults.cardColors(containerColor = Amber.copy(alpha = 0.2f))) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("اشتراک شما تمام شده؛ برای دیدن شمارهٔ صاحب بار حساب را شارژ کنید.", Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = onOpenPlans) { Text("شارژ") }
                            }
                        }
                    }
                    if (s.items.isEmpty()) item {
                        Text(
                            "فعلاً باری در ۱۰۰ کیلومتری شما برای این نوع وسیله نیست. بار جدید که بیاید خبرتان می‌کنیم.",
                            Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center,
                        )
                    }
                    items(s.items, key = { it.id }) { c ->
                        CargoCard(c, onCall = { context.dial(it) }, onOpenPlans = onOpenPlans)
                    }
                }
            }
        }
    }
}

@Composable
private fun CargoCard(c: Cargo, onCall: (String) -> Unit, onOpenPlans: () -> Unit) {
    Card(elevation = CardDefaults.cardElevation(2.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.fromPlace + (c.toPlace?.let { "  ←  $it" } ?: ""),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (c.verified) Icon(
                    Icons.Filled.Verified, "تأییدشده",
                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                c.distanceKm?.let { Info("فاصله", "${it.roundToInt().fa()} کیلومتر") }
                Info("زمان", timeAgo(c.createdAt))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                c.carName?.let { Info("وسیله", it) }
                c.weight?.takeIf { it.isNotBlank() }?.let { Info("وزن", it.faDigits()) }
                c.fare?.takeIf { it.isNotBlank() }?.let { Info("کرایه", it.faDigits()) }
            }
            c.description?.takeIf { it.isNotBlank() }?.let {
                Text(it.faDigits(), style = MaterialTheme.typography.bodyMedium)
            }
            if (c.phone != null) {
                Button(onClick = { onCall(c.phone) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Call, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تماس با صاحب بار  ${c.phone.faDigits()}")
                }
            } else {
                OutlinedButton(onClick = onOpenPlans, modifier = Modifier.fillMaxWidth()) {
                    Text("برای دیدن شماره، اشتراک را شارژ کنید")
                }
            }
        }
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row {
        Text("$label: ", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}
