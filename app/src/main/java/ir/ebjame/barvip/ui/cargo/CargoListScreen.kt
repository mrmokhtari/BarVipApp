package ir.ebjame.barvip.ui.cargo

import androidx.compose.foundation.layout.Arrangement
import ir.ebjame.barvip.ui.openUrl
import ir.ebjame.barvip.data.CallOutcome
import ir.ebjame.barvip.data.CallController
import ir.ebjame.barvip.BuildConfig
import androidx.compose.material3.AlertDialog
import ir.ebjame.barvip.location.Permissions
import ir.ebjame.barvip.location.LocationTrackingService
import ir.ebjame.barvip.data.Announcer
import ir.ebjame.barvip.ui.support.FraudReportContent
import androidx.compose.material3.TextButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import android.widget.Toast
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ButtonDefaults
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
    /** 409 location_mismatch: message سرور؛ با دکمهٔ «شروع دریافت بار» */
    val mismatch: String? = null,
    /** bottom sheet سابقهٔ اعلام‌کننده برای بار نامشخص */
    val sheet: AnnouncerSheet? = null,
    /** دکمهٔ تماسی که منتظر جواب سرور است (cargoId به index) */
    val calling: Pair<Long, Int>? = null,
    /** calls_left_today آخرین تماس؛ فقط کمتر از ۱۰ نشان داده می‌شود */
    val callsLeftToday: Int? = null,
    val callDialog: CallDialog? = null,
    /** bottom sheet «⛔ گزارش کلاهبرداری» */
    val fraud: FraudSheet? = null,
    /** بعد از ارسال گزارش، همان گفتگو باز شود */
    val openChat: Long? = null,
    /** مقصد دلخواه دارد: دو تب «به مقصد من» (۰) و «همه بارها» (۱) */
    val hasDest: Boolean = false,
    val tab: Int = 0,
    val destTotal: Int? = null,
    val allTotal: Int? = null,
)

const val TAB_DEST = 0
const val TAB_ALL = 1

data class FraudSheet(val cargo: Cargo, val index: Int, val sending: Boolean = false, val error: String? = null)

/** پیام خطای تماس؛ kind مشخص می‌کند کنار «باشه» چه دکمه‌ای بیاید. */
data class CallDialog(val message: String, val kind: Kind) {
    enum class Kind { Plain, Charge, Support }
}

data class AnnouncerSheet(
    val cargo: Cargo,
    val loading: Boolean = true,
    val data: Announcer? = null,
    val error: String? = null,
)

class CargoViewModel(private val repo: Repository, dial: (String) -> Unit) : ViewModel() {
    val ui = MutableStateFlow(CargoUi())
    private val calls = CallController(repo::callNumber, dial)
    private var lastLoadAt = 0L
    private var blockedUntil = 0L        // بعد از 429 تا ۳۰ ثانیه دوباره نمی‌پرسد
    private var announcerBlockedUntil = 0L
    private var shownMaxId: Long? = null
    private var waitingForStartReport = false
    private val announcerCache = mutableMapOf<Long, Announcer>()
    private var seenDestVersion = repo.destVersion.value

    init {
        val has = repo.session.hasDestinations
        ui.update { it.copy(hasDest = has, tab = if (has) TAB_DEST else TAB_ALL) }
        load(first = true)
    }

    /** برگشت از صفحهٔ «مقصد دلخواه»: اگر مقصدها عوض شده، از تب «به مقصد من» دوباره گرفته شود. */
    fun onResume() {
        val v = repo.destVersion.value
        if (v == seenDestVersion) return
        seenDestVersion = v
        val has = repo.session.hasDestinations
        ui.update { it.copy(hasDest = has, tab = if (has) TAB_DEST else TAB_ALL) }
        load(first = true)
    }

    fun selectTab(t: Int) {
        if (t == ui.value.tab) return
        ui.update { it.copy(tab = t) }
        load(first = true)
    }

    /** سقف سرور ۶۰ بار در ساعت است: تازه‌سازی خودکار فقط وقتی new_count بار تازه خبر داده، و حداقل هر ۶۰ ثانیه. */
    fun onTrackingUpdate(maxCargoId: Long?, newCount: Int) {
        if (newCount <= 0 || maxCargoId == null || maxCargoId == shownMaxId) return
        if (System.currentTimeMillis() - lastLoadAt < 60_000) return
        load()
    }

    /** بعد از «شروع دریافت بار» (location_mismatch/no_location)، با اولین گزارش موفق فهرست دوباره گرفته شود. */
    fun startRequested() { waitingForStartReport = true; ui.update { it.copy(mismatch = null, error = null, loading = true) } }
    fun onReported() {
        if (!waitingForStartReport) return
        waitingForStartReport = false
        load(first = true)
    }

    fun load(first: Boolean = false) {
        val now = System.currentTimeMillis()
        if (now < blockedUntil) {
            ui.update { it.copy(refreshing = false, loading = false, error = "درخواست‌ها زیاد بود؛ کمی بعد دوباره امتحان کنید.") }
            return
        }
        lastLoadAt = now
        ui.update { if (first) it.copy(loading = true, error = null) else it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            // بدون مختصات: سرور اطراف آخرین موقعیت گزارش‌شدهٔ خود حساب را می‌دهد
            val st = ui.value
            val onlyDest = st.hasDest && st.tab == TAB_DEST
            repo.cargos(onlyDest)
                .onSuccess { r ->
                    // سرور مقصد دارد ولی اپ خبر نداشت (مثلاً نصب دوباره): به تب «به مقصد من» برود
                    if (r.hasDestinations && !st.hasDest) {
                        ui.update { it.copy(hasDest = true, tab = TAB_DEST) }
                        load(first = true); return@onSuccess
                    }
                    shownMaxId = r.maxCargoId
                    TrackingState.update { it.copy(newCount = 0, nearbyCount = r.allTotal ?: r.total, destCount = r.destTotal) }
                    ui.update {
                        it.copy(
                            loading = false, refreshing = false, noLocation = false, mismatch = null, error = null,
                            items = r.items, total = r.total, subscriptionActive = r.subscriptionActive,
                            hasDest = r.hasDestinations, tab = if (r.hasDestinations) it.tab else TAB_ALL,
                            destTotal = r.destTotal, allTotal = r.allTotal ?: r.total,
                        )
                    }
                }
                .onFailure { e ->
                    val err = e.toAppError()
                    if (err.code == "rate_limited") blockedUntil = System.currentTimeMillis() + 30_000
                    ui.update {
                        it.copy(
                            loading = false, refreshing = false,
                            noLocation = err.code == "no_location",            // اول باید POST location فرستاده شود
                            mismatch = if (err.code == "location_mismatch") err.message else null,
                            error = err.message,
                        )
                    }
                }
        }
    }

    /** فقط برای بار نامشخص و فقط وقتی راننده آن را باز می‌کند. */
    fun openAnnouncer(c: Cargo) {
        if (c.verified) return
        announcerCache[c.id]?.let { cached ->
            ui.update { it.copy(sheet = AnnouncerSheet(c, loading = false, data = cached)) }
            return
        }
        if (System.currentTimeMillis() < announcerBlockedUntil) {
            ui.update { it.copy(sheet = AnnouncerSheet(c, loading = false, error = "درخواست‌ها زیاد بود؛ کمی بعد دوباره امتحان کنید.")) }
            return
        }
        ui.update { it.copy(sheet = AnnouncerSheet(c)) }
        viewModelScope.launch {
            repo.announcer(c.id)
                .onSuccess { a ->
                    announcerCache[c.id] = a
                    ui.update { st -> st.sheet?.takeIf { it.cargo.id == c.id }?.let { st.copy(sheet = it.copy(loading = false, data = a)) } ?: st }
                }
                .onFailure { e ->
                    val err = e.toAppError()
                    if (err.code == "rate_limited") announcerBlockedUntil = System.currentTimeMillis() + 30_000
                    val msg = if (err.code == "cargo_not_found") "این بار دیگر موجود نیست." else err.message
                    ui.update { st -> st.sheet?.takeIf { it.cargo.id == c.id }?.let { st.copy(sheet = it.copy(loading = false, error = msg)) } ?: st }
                }
        }
    }

    fun closeAnnouncer() = ui.update { it.copy(sheet = null) }

    /** دکمهٔ تماس: تا جواب برسد غیرفعال است؛ شماره فقط به شماره‌گیر می‌رود. */
    fun call(cargoId: Long, index: Int) {
        if (ui.value.calling != null) return
        ui.update { it.copy(calling = cargoId to index) }
        viewModelScope.launch {
            val outcome = calls.call(cargoId, index)
            ui.update {
                when (outcome) {
                    is CallOutcome.Dialed -> it.copy(calling = null, callsLeftToday = outcome.callsLeftToday)
                    is CallOutcome.NeedCharge -> it.copy(calling = null, callDialog = CallDialog(outcome.message, CallDialog.Kind.Charge))
                    is CallOutcome.LimitReached -> it.copy(calling = null, callDialog = CallDialog(outcome.message, CallDialog.Kind.Support))
                    is CallOutcome.Failed -> it.copy(calling = null, callDialog = CallDialog(outcome.message, CallDialog.Kind.Plain))
                }
            }
        }
    }

    fun closeCallDialog() = ui.update { it.copy(callDialog = null) }

    /** گزارش کلاهبرداری روی یک بار؛ از صفحهٔ سابقه، همان index از پیش انتخاب می‌شود. */
    fun openFraud(c: Cargo, index: Int = 1) =
        ui.update { it.copy(sheet = null, fraud = FraudSheet(c, index.coerceIn(1, maxOf(1, c.phoneCount)))) }

    fun closeFraud() = ui.update { if (it.fraud?.sending == true) it else it.copy(fraud = null) }

    fun sendFraud(index: Int, text: String) {
        val f = ui.value.fraud ?: return
        if (f.sending) return
        ui.update { it.copy(fraud = f.copy(index = index, sending = true, error = null)) }
        viewModelScope.launch {
            // فقط cargo_id و phone_index؛ خود شماره هیچ‌جا فرستاده یا نمایش داده نمی‌شود
            repo.reportFraud(f.cargo.id, index, text)
                .onSuccess { t -> ui.update { it.copy(fraud = null, openChat = t.id) } }
                .onFailure { e ->
                    val err = e.toAppError()
                    val msg = if (err.code == "cargo_not_found") "این بار دیگر موجود نیست." else err.message
                    ui.update { st -> st.copy(fraud = st.fraud?.copy(sending = false, error = msg)) }
                }
        }
    }

    fun chatOpened() = ui.update { it.copy(openChat = null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CargoListScreen(
    onBack: () -> Unit,
    onOpenPlans: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenChat: (Long) -> Unit,
    onOpenDestinations: () -> Unit = {},
) {
    val context = LocalContext.current
    val vm: CargoViewModel = viewModel(factory = viewModelFactory {
        initializer {
            val app = context.applicationContext
            CargoViewModel(context.repository) { phone -> app.dial(phone) }
        }
    })
    val s by vm.ui.collectAsStateWithLifecycle()

    val tracking by TrackingState.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { Notifications.cancelNewCargo(context) }
    LaunchedEffect(tracking.maxCargoId) { vm.onTrackingUpdate(tracking.maxCargoId, tracking.newCount) }
    LaunchedEffect(tracking.lastSyncAt) { if (tracking.lastSyncAt != null) vm.onReported() }
    LaunchedEffect(s.openChat) { s.openChat?.let { vm.chatOpened(); onOpenChat(it) } }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        vm.onResume()
        onPauseOrDispose { }
    }

    /** «شروع دریافت بار»: همان POST location با start=true؛ بعد از اولین پاسخ فهرست دوباره گرفته می‌شود. */
    fun startTracking() {
        if (!Permissions.hasLocation(context) || !Permissions.isLocationEnabled(context)) {
            Toast.makeText(context, "اجازهٔ موقعیت یا موقعیت‌یاب خاموش است؛ از صفحهٔ اصلی «شروع دریافت بار» را بزنید.", Toast.LENGTH_LONG).show()
            onBack(); return
        }
        vm.startRequested()
        LocationTrackingService.start(context)
    }

    Scaffold(
        topBar = {
            BarTopBar(
                title = if (s.loading) "بارهای اطراف" else "بارهای اطراف (${(s.allTotal ?: s.total).fa()})",
                onBack = onBack,
                actions = {
                    TextButton(onClick = onOpenDestinations) { Text("🎯 مقصد", fontWeight = FontWeight.Bold) }
                    IconButton(onClick = { vm.load() }) { Icon(Icons.Filled.Refresh, "تازه کردن") }
                },
            )
        },
    ) { outerPad ->
      Column(Modifier.fillMaxSize().padding(outerPad)) {
        if (s.hasDest) androidx.compose.material3.TabRow(selectedTabIndex = s.tab) {
            androidx.compose.material3.Tab(
                selected = s.tab == TAB_DEST, onClick = { vm.selectTab(TAB_DEST) },
                text = { Text("🎯 به مقصد من" + (s.destTotal?.let { " (${it.fa()})" } ?: ""), fontWeight = FontWeight.Bold) },
            )
            androidx.compose.material3.Tab(
                selected = s.tab == TAB_ALL, onClick = { vm.selectTab(TAB_ALL) },
                text = { Text("همه بارها" + (s.allTotal?.let { " (${it.fa()})" } ?: ""), fontWeight = FontWeight.Bold) },
            )
        }
        val pad = PaddingValues(0.dp)
        when {
            s.loading -> LoadingBox(Modifier.padding(pad))
            s.mismatch != null || s.noLocation -> Column(
                Modifier.fillMaxSize().padding(pad).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    s.mismatch ?: "هنوز لوکیشنی از شما ثبت نشده. برای دیدن بارهای اطراف، دریافت بار را شروع کنید.",
                    textAlign = TextAlign.Center, color = Ink,
                )
                Button(onClick = { startTracking() }) { Text("شروع دریافت بار") }
            }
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
                    if (!s.hasDest) item {
                        // معرفی «مقصد دلخواه» برای کسی که هنوز انتخاب نکرده
                        Card(
                            Modifier.fillMaxWidth().clickable(onClick = onOpenDestinations),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F0FE), contentColor = Ink),
                        ) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("🎯 مقصد دلخواه: شهر یا استانی که می‌خواهید بروید را انتخاب کنید تا بارهای همان مسیر جدا بیاید.", Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = onOpenDestinations) { Text("انتخاب", fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                    if (s.items.isEmpty()) item {
                        if (s.hasDest && s.tab == TAB_DEST) Column(
                            Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "فعلاً باری از اطراف شما به مقصدهای انتخابی‌تان نیست. بار تازه به این مقصدها که بیاید خبرتان می‌کنیم.",
                                textAlign = TextAlign.Center,
                            )
                            if ((s.allTotal ?: 0) > 0) OutlinedButton(onClick = { vm.selectTab(TAB_ALL) }) {
                                Text("دیدن همهٔ بارها (${(s.allTotal ?: 0).fa()})")
                            }
                            TextButton(onClick = onOpenDestinations) { Text("تغییر مقصدها") }
                        } else Text(
                            "فعلاً باری در ۱۰۰ کیلومتری شما برای این نوع وسیله نیست. بار جدید که بیاید خبرتان می‌کنیم.",
                            Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center,
                        )
                    }
                    items(s.items, key = { it.id }) { c ->
                        CargoCard(
                            c,
                            showDestBadge = s.hasDest && s.tab == TAB_ALL && c.destMatch,
                            subscriptionActive = s.subscriptionActive,
                            calling = s.calling,
                            callsLeftToday = s.callsLeftToday,
                            onCall = { index -> vm.call(c.id, index) },
                            onOpenPlans = onOpenPlans,
                            onOpenAnnouncer = { vm.openAnnouncer(c) },
                            onReportFraud = { vm.openFraud(c) },
                        )
                    }
                }
            }
        }
      }
    }

    s.callDialog?.let { d ->
        AlertDialog(
            onDismissRequest = vm::closeCallDialog,
            text = { Text(d.message, color = Ink) },
            confirmButton = {
                when (d.kind) {
                    CallDialog.Kind.Charge -> TextButton(onClick = { vm.closeCallDialog(); onOpenPlans() }) { Text("شارژ حساب") }
                    CallDialog.Kind.Support -> TextButton(onClick = { vm.closeCallDialog(); context.openUrl(BuildConfig.BOT_URL_BALE) }) { Text("پشتیبانی") }
                    CallDialog.Kind.Plain -> TextButton(onClick = vm::closeCallDialog) { Text("باشه") }
                }
            },
            dismissButton = {
                Row {
                    // «سؤال دارید؟» → پشتیبانی داخل اپ (لینک بله هم در دکمهٔ «پشتیبانی» می‌ماند)
                    if (d.kind == CallDialog.Kind.Support) TextButton(onClick = { vm.closeCallDialog(); onOpenSupport() }) { Text("سؤال دارید؟") }
                    if (d.kind != CallDialog.Kind.Plain) TextButton(onClick = vm::closeCallDialog) { Text("بستن") }
                }
            },
        )
    }

    s.sheet?.let { sheet ->
        ModalBottomSheet(onDismissRequest = vm::closeAnnouncer, containerColor = Color.White) {
            AnnouncerSheetContent(sheet, onReport = { index -> vm.openFraud(sheet.cargo, index) })
        }
    }

    s.fraud?.let { f ->
        ModalBottomSheet(onDismissRequest = vm::closeFraud, containerColor = Color.White) {
            FraudReportContent(
                phoneCount = f.cargo.phoneCount,
                initialIndex = f.index,
                sending = f.sending,
                error = f.error,
                onSend = vm::sendFraud,
            )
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
private fun CargoCard(
    c: Cargo,
    showDestBadge: Boolean,
    subscriptionActive: Boolean,
    calling: Pair<Long, Int>?,
    callsLeftToday: Int?,
    onCall: (index: Int) -> Unit,
    onOpenPlans: () -> Unit,
    onOpenAnnouncer: () -> Unit,
    onReportFraud: () -> Unit,
) {
    val bg = if (c.verified) VerifiedBg else UnknownBg
    val edge = if (c.verified) VerifiedEdge else UnknownEdge
    val badgeInk = if (c.verified) VerifiedInk else UnknownInk

    Card(
        // فقط بار نامشخص جزئیات (سابقهٔ اعلام‌کننده) دارد
        modifier = if (c.verified) Modifier else Modifier.clickable(onClick = onOpenAnnouncer),
        colors = CardDefaults.cardColors(containerColor = bg, contentColor = Ink),
        border = BorderStroke(1.5.dp, edge),
        elevation = CardDefaults.cardElevation(1.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides Ink) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (c.verified) "✅ خوش‌سابقه" else "⚠️ نامشخص",
                        color = badgeInk, fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (showDestBadge) Text(
                        "🎯 به مقصد شما",
                        color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.background(Color(0xFF1565C0), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                    if (!c.verified) TextButton(onClick = onOpenAnnouncer) {
                        Text("سابقهٔ اعلام‌کننده", color = badgeInk, fontWeight = FontWeight.Bold)
                    }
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
                // description را سرور پوشانده است؛ اپ پوشاندن جداگانه‌ای انجام نمی‌دهد
                c.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it.faDigits(), color = Ink, style = MaterialTheme.typography.bodyLarge)
                }
                if (subscriptionActive) {
                    // phone_count دکمه؛ شماره فقط با زدن دکمه از سرور گرفته و به شماره‌گیر داده می‌شود
                    for (index in 1..c.phoneCount) {
                        val busy = calling == (c.id to index)
                        Button(
                            onClick = { onCall(index) },
                            enabled = calling == null,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CallGreen, contentColor = Color.White,
                                disabledContainerColor = CallGreen.copy(alpha = 0.55f), disabledContentColor = Color.White,
                            ),
                        ) {
                            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                            else Icon(Icons.Filled.Call, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (c.phoneCount == 1) "تماس با صاحب بار" else "تماس ${index.fa()}",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (c.phoneCount > 0 && callsLeftToday != null && callsLeftToday < 10) {
                        Text("${callsLeftToday.fa()} تماس دیگر تا فردا", color = InkSoft, style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    OutlinedButton(
                        onClick = onOpenPlans,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink),
                        border = BorderStroke(1.dp, InkSoft),
                    ) { Text("شارژ حساب", fontWeight = FontWeight.Bold) }
                }
                // ⛔ گزارش کلاهبرداری روی این بار
                TextButton(onClick = onReportFraud) {
                    Text("⛔ گزارش کلاهبرداری", color = Color(0xFFB71C1C), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun RiskTone.bg() = when (this) {
    RiskTone.Green -> Color(0xFFE6F7E6); RiskTone.Yellow -> Color(0xFFFFF6CC)
    RiskTone.Orange -> Color(0xFFFFE6CC); RiskTone.Red -> Color(0xFFFDE2E1)
}
private fun RiskTone.ink() = when (this) {
    RiskTone.Green -> Color(0xFF1B5E20); RiskTone.Yellow -> Color(0xFF5C4300)
    RiskTone.Orange -> Color(0xFF8A3B00); RiskTone.Red -> Color(0xFFB71C1C)
}

/** سابقهٔ اعلام‌کنندهٔ بار نامشخص (همان چیزی که ربات نشان می‌دهد). */
@Composable
private fun AnnouncerSheetContent(sheet: AnnouncerSheet, onReport: (index: Int) -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("سابقهٔ اعلام‌کننده", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Ink)
        Text(
            (sheet.cargo.fromPlace ?: "مبدأ نامشخص") + (sheet.cargo.toPlace?.let { "  ←  $it" } ?: ""),
            color = InkSoft,
        )
        when {
            sheet.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("در حال گرفتن سابقه…", color = Ink)
            }
            sheet.error != null -> Text(sheet.error, color = Color(0xFFB71C1C), fontWeight = FontWeight.Bold)
            sheet.data != null && sheet.data.phones.isEmpty() ->
                Text("سابقه‌ای برای اعلام‌کنندهٔ این بار ثبت نشده است.", color = Ink)
            sheet.data != null -> sheet.data.phones.forEach { p ->
                val tone = riskTone(p.riskLevel)
                Card(colors = CardDefaults.cardColors(containerColor = tone.bg(), contentColor = Ink)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        // خود شماره نمایش داده نمی‌شود
                        Text(
                            if (sheet.data.phones.size == 1) "شمارهٔ اعلام‌کننده" else "شمارهٔ ${p.index.fa()} اعلام‌کننده",
                            fontWeight = FontWeight.Bold, color = Ink,
                        )
                        Text(announcerSummary(p), color = Ink)
                        Text(riskText(p), color = tone.ink(), fontWeight = FontWeight.Bold)
                        if (p.fraudReported) Text(
                            FRAUD_LABEL,
                            color = Color.White, fontWeight = FontWeight.Bold,
                            modifier = Modifier.background(Color(0xFFC62828), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                        TextButton(onClick = { onReport(p.index) }) {
                            Text("گزارش این شماره", color = Color(0xFFB71C1C), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        Text(RESPONSIBILITY_NOTE, color = Ink, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row {
        Text("$label: ", color = InkSoft, style = MaterialTheme.typography.bodyMedium)
        Text(value, color = Ink, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    }
}
