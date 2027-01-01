package ir.ebjame.barvip.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import ir.ebjame.barvip.BarVipApp
import ir.ebjame.barvip.BuildConfig
import ir.ebjame.barvip.data.TrackingState
import ir.ebjame.barvip.notify.Notifications
import ir.ebjame.barvip.update.UpdateState
import ir.ebjame.barvip.update.VersionInfo
import ir.ebjame.barvip.util.faDigits
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.style.TextAlign
import ir.ebjame.barvip.data.PaymentCheck
import ir.ebjame.barvip.util.daysLeft
import ir.ebjame.barvip.util.fa
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import ir.ebjame.barvip.ui.support.SupportChatScreen
import ir.ebjame.barvip.ui.support.SupportListScreen
import ir.ebjame.barvip.location.LocationTrackingService
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.ui.cargo.CargoListScreen
import ir.ebjame.barvip.ui.home.HomeScreen
import ir.ebjame.barvip.ui.login.LoginScreen
import ir.ebjame.barvip.ui.news.NewsScreen
import ir.ebjame.barvip.ui.destination.DestinationScreen
import ir.ebjame.barvip.ui.plans.PlansScreen
import ir.ebjame.barvip.ui.referral.ReferralScreen
import ir.ebjame.barvip.ui.vehicle.VehicleScreen
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@Composable
private fun UpdateDialog(info: VersionInfo, onDownload: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("نسخهٔ جدید آمده" + (info.versionName?.let { " (${it.faDigits()})" } ?: "")) },
        text = { Text(info.notes?.takeIf { it.isNotBlank() } ?: "نسخهٔ جدید اعلام بار ویژه آماده است.") },
        confirmButton = { TextButton(onClick = onDownload) { Text("دریافت نسخهٔ جدید") } },
        dismissButton = { TextButton(onClick = onLater) { Text("بعداً") } },
    )
}

/** به‌روزرسانی اجباری: بدون «بعداً»؛ اپ تا نصب نسخهٔ جدید کار نمی‌کند. */
@Composable
private fun ForceUpdateScreen(info: VersionInfo) {
    val context = LocalContext.current
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("نسخهٔ جدید آمده", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            info.notes?.takeIf { it.isNotBlank() } ?: "برای ادامهٔ کار باید نسخهٔ جدید اعلام بار ویژه را نصب کنید.",
            textAlign = TextAlign.Center,
        )
        Text(
            "تا نصب نسخهٔ جدید، اپ و دریافت بار کار نمی‌کنند.",
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error,
        )
        Button(onClick = { context.openDownload(info.url) }, modifier = Modifier.fillMaxWidth()) { Text("دریافت نسخهٔ جدید") }
    }
}

/** «دریافت نسخهٔ جدید» فقط url را در مرورگر باز می‌کند (نصب درون‌اپی نداریم). */
private fun android.content.Context.openDownload(url: String?) {
    val safe = url?.takeIf { it.startsWith("https://") } ?: "https://ebjame.ir/download/barvip.apk"
    openUrl(safe)
}

sealed interface PayUi {
    data object Checking : PayUi
    data class Extended(val daysLeft: Int) : PayUi
    data class Pending(val failedRedirect: Boolean) : PayUi
}

@Composable
private fun PaymentDialog(p: PayUi, onClose: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { if (p !is PayUi.Checking) onClose() },
        title = {
            Text(
                when (p) {
                    PayUi.Checking -> "در حال بررسی پرداخت…"
                    is PayUi.Extended -> "اشتراک تمدید شد"
                    is PayUi.Pending -> if (p.failedRedirect) "پرداخت انجام نشد" else "پرداخت در حال بررسی است"
                }
            )
        },
        text = {
            when (p) {
                PayUi.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp)); Spacer(Modifier.width(12.dp))
                    Text("چند لحظه صبر کنید؛ وضعیت اشتراک از سرور پرسیده می‌شود.")
                }
                is PayUi.Extended -> Text("اشتراک شما فعال است: ${p.daysLeft.fa()} روز مانده.")
                is PayUi.Pending -> Text(
                    if (p.failedRedirect) "درگاه پرداخت را ناموفق اعلام کرد. اگر وجه از حساب شما کسر شده، با پشتیبانی تماس بگیرید."
                    else "پرداخت در حال بررسی است. اگر وجه کسر شده و تا چند دقیقهٔ دیگر اشتراک تمدید نشد، با پشتیبانی تماس بگیرید."
                )
            }
        },
        confirmButton = {
            if (p !is PayUi.Checking) TextButton(onClick = onClose) { Text("باشه") }
        },
        dismissButton = {
            if (p is PayUi.Pending) TextButton(onClick = { context.openUrl(BuildConfig.BOT_URL_BALE); onClose() }) {
                Text("پشتیبانی (ربات)")
            }
        },
    )
}

object Routes {
    const val LOGIN = "login"
    const val HOME = "home"
    const val VEHICLE = "vehicle"
    const val CARGOS = "cargos"
    const val PLANS = "plans"
    const val REFERRALS = "referrals"
    const val SUPPORT = "support"
    const val SUPPORT_CHAT = "support/{id}"
    const val NEWS = "news"
    const val DESTINATIONS = "destinations"
    fun supportChat(id: Long) = "support/$id"
}

@Composable
fun AppNav(events: StateFlow<ExternalEvent?>, consume: () -> Unit) {
    val context = LocalContext.current
    val repo = context.repository
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val loggedIn by repo.session.loggedIn.collectAsStateWithLifecycle()
    val event by events.collectAsStateWithLifecycle()

    // اگر نشست تمام شد (refresh ناموفق، خروج یا ورود روی گوشی دیگر) به صفحهٔ ورود برگرد
    LaunchedEffect(loggedIn) {
        if (!loggedIn) {
            // سرویس پس‌زمینه و اعلان دائمی بسته شوند (به سرور خبر داده نمی‌شود؛ نشستی نمانده)
            LocationTrackingService.stop(context, notifyServer = false)
            androidx.core.app.NotificationManagerCompat.from(context).cancel(Notifications.ID_TRACKING)
        }
        val current = nav.currentDestination ?: return@LaunchedEffect
        if (!loggedIn && current.route != Routes.LOGIN) {
            nav.navigate(Routes.LOGIN) { popUpTo(nav.graph.id) { inclusive = true } }
        }
    }

    // پیام خروج اجباری (session_replaced): message سرور در یک دیالوگ
    val logoutReason by repo.session.logoutReason.collectAsStateWithLifecycle()
    logoutReason?.let { msg ->
        AlertDialog(
            onDismissRequest = { repo.session.consumeLogoutReason() },
            title = { Text("از حساب خارج شدید") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { repo.session.consumeLogoutReason() }) { Text("باشه") } },
        )
    }

    // ---- بررسی پرداخت: deep link مدرک نیست؛ GET me و مقایسهٔ subscription_expires_at ----
    var payUi by remember { mutableStateOf<PayUi?>(null) }
    var checking by remember { mutableStateOf(false) }
    fun checkPayment(returnedOk: Boolean?) {
        if (checking) return
        checking = true
        payUi = PayUi.Checking
        scope.launch {
            payUi = when (val r = repo.checkPendingPayment()) {
                is PaymentCheck.Extended -> PayUi.Extended(daysLeft(r.newExpiresAt))
                PaymentCheck.Pending -> PayUi.Pending(failedRedirect = returnedOk == false)
                PaymentCheck.NothingPending -> if (returnedOk == false) PayUi.Pending(true) else null
            }
            checking = false
        }
    }
    // وقتی اپ دوباره جلو آمد و پرداختی در انتظار بررسی است
    LifecycleResumeEffect(loggedIn) {
        if (loggedIn && repo.hasPendingPayment()) checkPayment(null)
        onPauseOrDispose { }
    }

    LaunchedEffect(event, loggedIn) {
        val e = event ?: return@LaunchedEffect
        if (!loggedIn) { consume(); return@LaunchedEffect }
        when (e) {
            ExternalEvent.OpenCargos -> nav.navigate(Routes.CARGOS) { launchSingleTop = true }
            ExternalEvent.OpenVehicle -> nav.navigate(Routes.VEHICLE) { launchSingleTop = true }
            ExternalEvent.OpenSupport -> nav.navigate(Routes.SUPPORT) { launchSingleTop = true }
            ExternalEvent.OpenNews -> nav.navigate(Routes.NEWS) { launchSingleTop = true }
            is ExternalEvent.PaymentReturned -> {
                nav.popBackStack(Routes.HOME, inclusive = false)
                checkPayment(e.ok)
            }
        }
        consume()
    }

    // نسخهٔ بازار: خریدی که پرداخت شده ولی به سرور نرسیده (اپ بسته شد، اینترنت قطع شد) با هر
    // ورود/باز شدن اپ دوباره به سرور داده می‌شود؛ سرور idempotent است و دوبار شارژ نمی‌کند.
    val storeCheckout = remember {
        context.findActivity()?.let(ir.ebjame.barvip.billing.StoreProvider::client)
            ?.let { ir.ebjame.barvip.billing.StoreCheckout(it, repo.storeBackend) }
    }
    LaunchedEffect(loggedIn) {
        val c = storeCheckout ?: return@LaunchedEffect
        if (!loggedIn) return@LaunchedEffect
        if (c.recover() > 0) repo.me.value?.let { payUi = PayUi.Extended(daysLeft(it.subscriptionExpiresAt)) }
    }

    payUi?.let { p -> PaymentDialog(p, onClose = { payUi = null }) }

    // ---- نسخهٔ جدید (version.json روی هاست سایت؛ هر ۶ ساعت، بی‌صدا در صورت خطا) ----
    val updates = (context.applicationContext as BarVipApp).updates
    var update by remember { mutableStateOf(updates.cachedState()) }
    LifecycleResumeEffect(Unit) {
        val job = scope.launch {
            val st = updates.checkIfDue()
            if (st is UpdateState.Forced && update !is UpdateState.Forced) {
                // اپ تا به‌روزرسانی کار نمی‌کند؛ سرویس پس‌زمینه هم بسته شود و راننده خبردار شود
                if (TrackingState.state.value.running) Notifications.showForceUpdate(context)
                LocationTrackingService.stop(context, notifyServer = false)
            }
            update = st
        }
        onPauseOrDispose { job.cancel() }
    }
    when (val u = update) {
        is UpdateState.Forced -> { ForceUpdateScreen(u.info); return }
        is UpdateState.Optional -> UpdateDialog(
            u.info,
            onDownload = { context.openDownload(u.info.url); updates.dismiss(u.info); update = UpdateState.None },
            onLater = { updates.dismiss(u.info); update = UpdateState.None },
        )
        UpdateState.None -> Unit
    }

    NavHost(navController = nav, startDestination = if (loggedIn) Routes.HOME else Routes.LOGIN) {
        composable(Routes.LOGIN) {
            LoginScreen(onLoggedIn = {
                nav.navigate(Routes.HOME) { popUpTo(Routes.LOGIN) { inclusive = true } }
            })
        }
        composable(Routes.HOME) {
            HomeScreen(
                onNeedVehicle = { nav.navigate(Routes.VEHICLE) { launchSingleTop = true } },
                onOpenCargos = { nav.navigate(Routes.CARGOS) { launchSingleTop = true } },
                onOpenPlans = { nav.navigate(Routes.PLANS) },
                onOpenReferrals = { nav.navigate(Routes.REFERRALS) },
                onChangeVehicle = { nav.navigate(Routes.VEHICLE) },
                onOpenSupport = { nav.navigate(Routes.SUPPORT) { launchSingleTop = true } },
                onOpenNews = { nav.navigate(Routes.NEWS) { launchSingleTop = true } },
                onOpenDestinations = { nav.navigate(Routes.DESTINATIONS) { launchSingleTop = true } },
            )
        }
        composable(Routes.DESTINATIONS) {
            DestinationScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.NEWS) {
            NewsScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.VEHICLE) {
            VehicleScreen(onDone = { nav.popBackStack() })
        }
        composable(Routes.CARGOS) {
            CargoListScreen(
                onBack = { nav.popBackStack() },
                onOpenPlans = { nav.navigate(Routes.PLANS) },
                onOpenSupport = { nav.navigate(Routes.SUPPORT) { launchSingleTop = true } },
                onOpenChat = { id -> nav.navigate(Routes.supportChat(id)) },
                onOpenDestinations = { nav.navigate(Routes.DESTINATIONS) { launchSingleTop = true } },
            )
        }
        composable(Routes.PLANS) {
            PlansScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.SUPPORT) {
            SupportListScreen(
                onBack = { nav.popBackStack() },
                onOpenChat = { id -> nav.navigate(Routes.supportChat(id)) },
            )
        }
        composable(
            Routes.SUPPORT_CHAT,
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { entry ->
            SupportChatScreen(
                ticketId = entry.arguments?.getLong("id") ?: 0L,
                onBack = { nav.popBackStack() },
                onOpenChat = { id -> nav.navigate(Routes.supportChat(id)) { popUpTo(Routes.SUPPORT) } },
            )
        }
        composable(Routes.REFERRALS) {
            ReferralScreen(onBack = { nav.popBackStack() })
        }
    }
}
