package ir.ebjame.barvip.ui.home

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.ebjame.barvip.BuildConfig
import ir.ebjame.barvip.data.Me
import ir.ebjame.barvip.data.TrackingInfo
import ir.ebjame.barvip.data.TrackingState
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.location.LocationTrackingService
import ir.ebjame.barvip.location.Permissions
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.ui.BarTopBar
import ir.ebjame.barvip.ui.theme.Danger
import ir.ebjame.barvip.util.daysLeft
import ir.ebjame.barvip.util.fa
import ir.ebjame.barvip.util.timeAgo
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    onNeedVehicle: () -> Unit,
    onOpenCargos: () -> Unit,
    onOpenPlans: () -> Unit,
    onOpenReferrals: () -> Unit,
    onChangeVehicle: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenNews: () -> Unit = {},
    onOpenDestinations: () -> Unit = {},
) {
    val context = LocalContext.current
    val repo = context.repository
    val scope = rememberCoroutineScope()
    val me by repo.me.collectAsStateWithLifecycle()
    val tracking by TrackingState.state.collectAsStateWithLifecycle()
    val newsLatest by repo.session.newsLatest.collectAsStateWithLifecycle()
    val newsSeen by repo.session.newsSeenId.collectAsStateWithLifecycle()
    val newsUnread = newsLatest > newsSeen

    var loadError by remember { mutableStateOf<String?>(null) }
    var askedThisSession by rememberSaveable { mutableStateOf(false) }
    var locationOff by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var hideBgHint by rememberSaveable { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }

    var userStartPending by rememberSaveable { mutableStateOf(false) }

    /** userStart = دکمهٔ «شروع» (start=true)؛ false = ادامهٔ ردیابیِ روشن (start=false). */
    fun tryStart(userStart: Boolean) {
        if (!Permissions.isLocationEnabled(context)) { locationOff = true; return }
        locationOff = false
        if (userStart) LocationTrackingService.start(context) else LocationTrackingService.resume(context)
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Permissions.hasLocation(context)) { permissionDenied = false; tryStart(userStartPending) }
        else permissionDenied = true
        userStartPending = false
    }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshTick++
    }

    fun startRequested() {
        if (Permissions.hasLocation(context)) tryStart(userStart = true)
        else { userStartPending = true; permLauncher.launch(Permissions.foregroundSet) }
    }

    // هر بار که صفحه دیده می‌شود: حساب را تازه کن و اگر لازم است دریافت بار را خودکار روشن کن
    LifecycleResumeEffect(Unit) {
        refreshTick++
        val job = scope.launch {
            repo.refreshMe()
                .onSuccess { loadError = null }
                .onFailure { if (repo.me.value == null) loadError = it.toAppError().message }
            repo.checkNews()
        }
        onPauseOrDispose { job.cancel() }
    }

    LaunchedEffect(me?.chatId, me?.carTopic, refreshTick) {
        val m = me ?: return@LaunchedEffect
        if (m.carTopic == null) { onNeedVehicle(); return@LaunchedEffect }
        if (repo.session.trackingWanted && !TrackingState.state.value.running) {
            if (Permissions.hasLocation(context)) tryStart(userStart = false)
            else if (!askedThisSession) { askedThisSession = true; permLauncher.launch(Permissions.foregroundSet) }
        }
    }

    var menu by remember { mutableStateOf(false) }

    // خوشامد یک‌باره بعد از ثبت‌نام با پیامک؛ وقتی وسیله انتخاب شد نشان داده می‌شود
    val welcome by repo.welcome.collectAsStateWithLifecycle()
    welcome?.let { gift ->
        if (me?.carTopic != null) AlertDialog(
            onDismissRequest = repo::dismissWelcome,
            title = { Text("خوش آمدید 🎉") },
            text = {
                Text(
                    if (gift > 0) "حساب شما ساخته شد و ${gift.fa()} روز اشتراک هدیه برایتان فعال شد. «شروع دریافت بار» را بزنید تا بارهای اطرافتان بیاید."
                    else "حساب شما ساخته شد. این شماره قبلاً از هدیهٔ ثبت‌نام استفاده کرده است؛ برای دیدن بارها اشتراک بخرید."
                )
            },
            confirmButton = {
                if (gift > 0) TextButton(onClick = repo::dismissWelcome) { Text("باشه") }
                else TextButton(onClick = { repo.dismissWelcome(); onOpenPlans() }) { Text("خرید اشتراک") }
            },
            dismissButton = if (gift > 0) null else ({ TextButton(onClick = repo::dismissWelcome) { Text("بعداً") } }),
        )
    }
    Scaffold(
        topBar = {
            BarTopBar(if (BuildConfig.SHOW_DEMO_LABEL) "اعلام بار ویژه (نمایشی)" else "اعلام بار ویژه", actions = {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "منو") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("شارژ اشتراک") }, onClick = { menu = false; onOpenPlans() })
                    DropdownMenuItem(text = { Text("دعوت دوستان و پورسانت") }, onClick = { menu = false; onOpenReferrals() })
                    DropdownMenuItem(text = { Text("پشتیبانی") }, onClick = { menu = false; onOpenSupport() })
                    DropdownMenuItem(text = { Text(if (newsUnread) "اخبار و اطلاعیه‌ها ●" else "اخبار و اطلاعیه‌ها") }, onClick = { menu = false; onOpenNews() })
                    DropdownMenuItem(text = { Text("🎯 مقصد دلخواه") }, onClick = { menu = false; onOpenDestinations() })
                    DropdownMenuItem(text = { Text("تغییر نوع وسیله") }, onClick = { menu = false; onChangeVehicle() })
                    DropdownMenuItem(text = { Text("خروج از حساب") }, onClick = {
                        menu = false
                        val wasRunning = TrackingState.state.value.running
                        LocationTrackingService.stop(context, notifyServer = false)
                        scope.launch {
                            // اول توقف را با توکن فعلی به سرور بگو، بعد خارج شو
                            if (wasRunning) repo.stopTracking()
                            repo.logout()
                        }
                    })
                }
            })
        },
    ) { pad ->
        val m = me
        if (m == null) {
            Column(
                Modifier.fillMaxSize().padding(pad).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (loadError == null) CircularProgressIndicator()
                else {
                    Text(loadError!!, textAlign = TextAlign.Center)
                    Button(onClick = { refreshTick++; scope.launch {
                        repo.refreshMe().onFailure { loadError = it.toAppError().message }
                    } }) { Text("تلاش دوباره") }
                }
            }
            return@Scaffold
        }

        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SubscriptionCard(m, onOpenPlans)
            // دکمهٔ کوچک «پشتیبانی» در صفحهٔ اصلی
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpenSupport) { Text("💬 پشتیبانی") }
                OutlinedButton(onClick = onOpenNews) { Text(if (newsUnread) "📢 اطلاعیه‌ها ● جدید" else "📢 اطلاعیه‌ها") }
            }
            VehicleRow(m, onChangeVehicle)
            TrackingCard(
                info = tracking,
                onStart = { startRequested() },
                onStop = { LocationTrackingService.stop(context, notifyServer = true) },
                onOpenCargos = onOpenCargos,
            )

            if (locationOff) HintCard(
                "موقعیت‌یاب (GPS) گوشی خاموش است. روشنش کنید تا بارهای اطراف پیدا شوند.",
                "روشن کردن موقعیت‌یاب",
            ) { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }

            if (permissionDenied) HintCard(
                "بدون اجازهٔ دسترسی به موقعیت، اپ نمی‌تواند بارهای اطراف را پیدا کند.",
                "رفتن به تنظیمات اپ",
            ) {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${context.packageName}"))
                )
            }

            // refreshTick باعث می‌شود بعد از برگشت از تنظیمات دوباره بررسی شود
            val needBg = refreshTick >= 0 && tracking.running && !Permissions.hasBackgroundLocation(context)
            if (needBg && !hideBgHint && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) HintCard(
                "برای اینکه لوکیشن حتی وقتی اپ بسته است خودکار فرستاده شود و بعد از خاموش‌وروشن شدن گوشی هم ادامه پیدا کند، در صفحهٔ بعد «همیشه اجازه بده» را انتخاب کنید.",
                "اجازهٔ همیشه",
                onDismiss = { hideBgHint = true },
            ) { bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }

            val pm = context.getSystemService(PowerManager::class.java)
            if (tracking.running && refreshTick >= 0 && !pm.isIgnoringBatteryOptimizations(context.packageName)) {
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                }) { Text("اگر گوشی اپ را می‌بندد: بهینه‌سازی باتری را برای «اعلام بار ویژه» خاموش کنید") }
            }
        }
    }
}

@Composable
private fun SubscriptionCard(m: Me, onOpenPlans: () -> Unit) {
    val days = daysLeft(m.subscriptionExpiresAt)
    val active = m.subscriptionActive && days > 0
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer else Danger.copy(alpha = 0.1f)
        )
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(m.name ?: m.phone ?: "راننده", fontWeight = FontWeight.Bold)
                Text(
                    if (active) "اشتراک فعال: ${days.fa()} روز مانده" else "اشتراک شما تمام شده است",
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else Danger,
                )
            }
            if (active) OutlinedButton(onClick = onOpenPlans) { Text("تمدید") }
            else Button(onClick = onOpenPlans) { Text("شارژ حساب") }
        }
    }
}

@Composable
private fun VehicleRow(m: Me, onChange: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("وسیله: ", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(m.carName ?: "انتخاب نشده", fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onChange) { Text("تغییر") }
    }
}

@Composable
private fun TrackingCard(
    info: TrackingInfo,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenCargos: () -> Unit,
) {
    Card(elevation = CardDefaults.cardElevation(3.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!info.running) {
                Text(
                    if (info.stoppedReason != null) "دریافت بار متوقف است" else "دریافت بار خاموش است",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    info.stoppedReason
                        ?: "با روشن کردن، موقعیت شما خودکار فرستاده می‌شود و تعداد بارهای ۱۰۰ کیلومتری‌تان را می‌بینید.",
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("شروع دریافت بار ✅") }
                info.error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                return@Column
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.LocationOn, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(4.dp))
                Text("موقعیت شما خودکار فرستاده می‌شود", color = MaterialTheme.colorScheme.primary)
            }

            when (val n = info.nearbyCount) {
                null -> {
                    CircularProgressIndicator(Modifier.size(36.dp))
                    Text(if (info.waitingForGps) "در حال پیدا کردن موقعیت…" else "در حال گرفتن تعداد بارها…")
                }
                else -> {
                    Text(n.fa(), fontSize = 64.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(if (n == 0) "فعلاً باری در ۱۰۰ کیلومتری شما نیست" else "بار در ۱۰۰ کیلومتری شما")
                    if (info.newCount > 0) AssistChip(onClick = onOpenCargos, label = { Text("${info.newCount.fa()} بار جدید") })
                }
            }
            info.lastSyncAt?.let {
                Text(
                    "به‌روزرسانی: ${timeAgo(it / 1000)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            info.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            Button(
                onClick = onOpenCargos,
                enabled = info.lat != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("مشاهدهٔ بارها") }
            OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text("بار گرفتم، دیگه نفرست ⛔️") }
        }
    }
}

@Composable
private fun HintCard(text: String, action: String, onDismiss: (() -> Unit)? = null, onAction: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text)
            Row {
                Button(onClick = onAction) { Text(action) }
                if (onDismiss != null) TextButton(onClick = onDismiss) { Text("بعداً") }
            }
        }
    }
}
