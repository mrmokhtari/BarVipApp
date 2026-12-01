package ir.ebjame.barvip.ui

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import ir.ebjame.barvip.location.LocationTrackingService
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.ui.cargo.CargoListScreen
import ir.ebjame.barvip.ui.home.HomeScreen
import ir.ebjame.barvip.ui.login.LoginScreen
import ir.ebjame.barvip.ui.plans.PlansScreen
import ir.ebjame.barvip.ui.referral.ReferralScreen
import ir.ebjame.barvip.ui.vehicle.VehicleScreen
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

object Routes {
    const val LOGIN = "login"
    const val HOME = "home"
    const val VEHICLE = "vehicle"
    const val CARGOS = "cargos"
    const val PLANS = "plans"
    const val REFERRALS = "referrals"
}

@Composable
fun AppNav(events: StateFlow<ExternalEvent?>, consume: () -> Unit) {
    val context = LocalContext.current
    val repo = context.repository
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val loggedIn by repo.session.loggedIn.collectAsStateWithLifecycle()
    val event by events.collectAsStateWithLifecycle()

    // اگر نشست تمام شد (refresh ناموفق یا خروج) به صفحهٔ ورود برگرد
    LaunchedEffect(loggedIn) {
        val current = nav.currentDestination ?: return@LaunchedEffect
        if (!loggedIn && current.route != Routes.LOGIN) {
            LocationTrackingService.stop(context, notifyServer = false)
            nav.navigate(Routes.LOGIN) { popUpTo(nav.graph.id) { inclusive = true } }
        }
    }

    LaunchedEffect(event, loggedIn) {
        val e = event ?: return@LaunchedEffect
        if (!loggedIn) { consume(); return@LaunchedEffect }
        when (e) {
            ExternalEvent.OpenCargos -> nav.navigate(Routes.CARGOS) { launchSingleTop = true }
            is ExternalEvent.PaymentReturned -> {
                nav.popBackStack(Routes.HOME, inclusive = false)
                Toast.makeText(
                    context,
                    if (e.ok) "پرداخت انجام شد؛ اشتراک به‌روز می‌شود." else "پرداخت انجام نشد.",
                    Toast.LENGTH_LONG
                ).show()
                scope.launch { repo.refreshMe() }
            }
        }
        consume()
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
            )
        }
        composable(Routes.VEHICLE) {
            VehicleScreen(onDone = { nav.popBackStack() })
        }
        composable(Routes.CARGOS) {
            CargoListScreen(onBack = { nav.popBackStack() }, onOpenPlans = { nav.navigate(Routes.PLANS) })
        }
        composable(Routes.PLANS) {
            PlansScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.REFERRALS) {
            ReferralScreen(onBack = { nav.popBackStack() })
        }
    }
}
