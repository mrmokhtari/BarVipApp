package ir.ebjame.barvip.ui.cargo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.BorderStroke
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
    private var lastLoadAt = 0L
    private var blockedUntil = 0L        // بعد از 429 تا ۳۰ ثانیه دوباره نمی‌پرسد
    private var shownMaxId: Long? = null

    init { load(first = true) }

    /** سقف سرور ۶۰ بار در ساعت است: تازه‌سازی خودکار فقط وقتی new_count بار تازه خبر داده، و حداقل هر ۶۰ ثانیه. */
    fun onTrackingUpdate(maxCargoId: Long?, newCount: Int) {
        if (newCount <= 0 || maxCargoId == null || maxCargoId == shownMaxId) return
        if (System.currentTimeMillis() - lastLoadAt < 60_000) return
        load()
    }

    fun load(first: Boolean = false) {
        val now = System.currentTimeMillis()
        if (now < blockedUntil) {
            ui.update { it.copy(refreshing = false, error = "درخواست‌ها زیاد بود؛ کمی بعد دوباره امتحان کنید.") }
            return
        }
        // مختصات اختیاری است؛ بدون آن سرور آخرین لوکیشن گزارش‌شده را استفاده می‌کند
        val t = TrackingState.state.value
        val loc = if (t.lat != null && t.lon != null) t.lat to t.lon else repo.session.lastLocation()
        lastLoadAt = now

        ui.update { if (first) it.copy(loading = true, error = null) else it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            repo.cargos(loc?.first, loc?.second)
                .onSuccess { r ->
                    shownMaxId = r.maxCargoId
                    TrackingState.update { it.copy(newCount = 0, nearbyCount = r.total) }
                    ui.update {
                        it.copy(
                            loading = false, refreshing = false, noLocation = false, error = null,
                            items = r.items, total = r.total, subscriptionActive = r.subscriptionActive,
                        )
                    }
                }
                .onFailure { e ->
                    val err = e.toAppError()
                    if (err.code == "rate_limited") blockedUntil = System.currentTimeMillis() + 30_000
                    ui.update {
                        it.copy(
                            loading = false, refreshing = false,
                            noLocation = err.code == "no_location",   // اول باید POST location فرستاده شود
                            error = err.message,
                        )
                    }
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

    val tracking by TrackingState.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { Notifications.cancelNewCargo(context) }
    LaunchedEffect(tracking.maxCargoId) { vm.onTrackingUpdate(tracking.maxCargoId, tracking.newCount) }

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
                "هنوز لوکیشنی از شما ثبت نشده. در صفحهٔ اصلی «شروع دریافت بار» را بزنید و چند لحظه صبر کنید.",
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
                        Card(colors = CardDefaults.cardColors(containerColor = UnknownBg, contentColor = Ink)) {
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

// رنگ‌ها ثابت و پررنگ‌اند تا در هر حالت گوشی (حالت تاریک، صرفه‌جویی باتری، تم سازنده) خوانا بمانند
private val Ink = Color(0xFF1A1A1A)            // متن اصلی
private val InkSoft = Color(0xFF3D3D3D)        // برچسب‌ها
private val VerifiedBg = Color(0xFFE6F7E6)     // سبز روشن
private val VerifiedEdge = Color(0xFF66BB6A)
private val VerifiedInk = Color(0xFF1B5E20)
private val UnknownBg = Color(0xFFFFF6CC)      // زرد روشن
private val UnknownEdge = Color(0xFFF2C230)
private val UnknownInk = Color(0xFF5C4300)
private val CallGreen = Color(0xFF2E7D32)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CargoCard(c: Cargo, onCall: (String) -> Unit, onOpenPlans: () -> Unit) {
    val bg = if (c.verified) VerifiedBg else UnknownBg
    val edge = if (c.verified) VerifiedEdge else UnknownEdge
    val badgeInk = if (c.verified) VerifiedInk else UnknownInk

    Card(
        colors = CardDefaults.cardColors(containerColor = bg, contentColor = Ink),
        border = BorderStroke(1.5.dp, edge),
        elevation = CardDefaults.cardElevation(1.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides Ink) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // نشان اعتبارسنجی
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (c.verified) Icons.Filled.Verified else Icons.Filled.HelpOutline,
                        contentDescription = null, tint = badgeInk, modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (c.verified) "تأییدشده (صاحب بار خوش‌سابقه)" else "اعتبارسنجی نامشخص",
                        color = badgeInk, fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Text(
                    (c.fromPlace ?: "مبدأ نامشخص") + (c.toPlace?.let { "  ←  $it" } ?: ""),
                    color = Ink, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Info("فاصله", "${c.distanceKm.roundToInt().fa()} کیلومتر")
                    Info("زمان", timeAgo(c.createdAt))
                    c.carName?.let { Info("وسیله", it) }
                    c.weight?.takeIf { it.isNotBlank() }?.let { Info("وزن", it.faDigits()) }
                    c.fare?.takeIf { it.isNotBlank() }?.let { Info("کرایه", it.faDigits()) }
                }
                c.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it.faDigits(), color = Ink, style = MaterialTheme.typography.bodyLarge)
                }
                if (c.phone != null) {
                    Button(
                        onClick = { onCall(c.phone) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = CallGreen, contentColor = Color.White),
                    ) {
                        Icon(Icons.Filled.Call, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تماس با صاحب بار  ${c.phone.faDigits()}", fontWeight = FontWeight.Bold)
                    }
                } else {
                    OutlinedButton(
                        onClick = onOpenPlans,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink),
                        border = BorderStroke(1.dp, InkSoft),
                    ) { Text("شارژ حساب (برای دیدن شماره)", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row {
        Text("$label: ", color = InkSoft, style = MaterialTheme.typography.bodyMedium)
        Text(value, color = Ink, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    }
}
