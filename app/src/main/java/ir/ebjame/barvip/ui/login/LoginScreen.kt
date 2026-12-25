package ir.ebjame.barvip.ui.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import ir.ebjame.barvip.BuildConfig
import ir.ebjame.barvip.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.ebjame.barvip.data.Repository
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.ui.openUrl
import ir.ebjame.barvip.util.fa
import ir.ebjame.barvip.util.faDigits
import ir.ebjame.barvip.util.latinDigits
import ir.ebjame.barvip.util.normalizeIranMobile
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUi(
    val step: Step = Step.Phone,
    val phone: String = "",
    val code: String = "",
    val sentVia: String? = null,
    val botUsername: String? = null,
    /** sent_via=sms و شماره هنوز حساب ندارد */
    val isNew: Boolean = false,
    val resendIn: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    /** not_registered یا bot_blocked: کارت راهنما با لینک هر دو ربات */
    val botHelp: BotHelp? = null,
) {
    enum class Step { Phone, Code }
    enum class BotHelp { NotRegistered, Blocked, DeviceLimit }
}

class LoginViewModel(private val repo: Repository) : ViewModel() {
    val ui = MutableStateFlow(LoginUi())

    fun onPhone(v: String) = ui.update { it.copy(phone = v.latinDigits().take(14), error = null, botHelp = null) }
    fun onCode(v: String) = ui.update { it.copy(code = v.latinDigits().filter(Char::isDigit).take(6), error = null) }
    fun back() = ui.update { it.copy(step = LoginUi.Step.Phone, code = "", error = null) }

    fun sendCode() {
        val phone = normalizeIranMobile(ui.value.phone)
        if (phone == null) { ui.update { it.copy(error = "شمارهٔ موبایل درست نیست (مثل ۰۹۱۲۳۴۵۶۷۸۹).") }; return }
        ui.update { it.copy(loading = true, error = null, botHelp = null) }
        viewModelScope.launch {
            repo.requestOtp(phone)
                .onSuccess { r ->
                    ui.update {
                        it.copy(
                            loading = false, step = LoginUi.Step.Code, phone = phone,
                            sentVia = r.sentVia, botUsername = r.botUsername, isNew = r.isNew, resendIn = r.resendAfter,
                        )
                    }
                    countdown()
                }
                .onFailure { e ->
                    val err = e.toAppError()
                    val help = when (err.code) {
                        "not_registered" -> LoginUi.BotHelp.NotRegistered
                        "bot_blocked" -> LoginUi.BotHelp.Blocked
                        else -> null
                    }
                    ui.update { it.copy(loading = false, error = err.message, botHelp = help) }
                    // ۴۲۹ برای کد ورود: ۶۰ ثانیه صبر (هدر Retry-After فرستاده نمی‌شود)
                    if (err.code == "rate_limited") { ui.update { it.copy(resendIn = 60) }; countdown() }
                }
        }
    }

    private var countdownJob: Job? = null

    private fun countdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch { tick() }
    }

    private suspend fun tick() {
        while (ui.value.resendIn > 0) { delay(1000); ui.update { it.copy(resendIn = it.resendIn - 1) } }
    }

    fun verify(onDone: () -> Unit) {
        val s = ui.value
        if (s.code.length != 6) { ui.update { it.copy(error = "کد ۶ رقمی را کامل وارد کنید.") }; return }
        ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            repo.verifyOtp(s.phone, s.code)
                .onSuccess { t ->
                    // اگر دریافت بار در سرور روشن است، اپ ادامه‌اش می‌دهد (start=false)؛ وگرنه منتظر «شروع»
                    repo.session.trackingWanted = t.user?.trackingActive == true
                    ui.update { it.copy(loading = false) }
                    onDone()
                }
                .onFailure { e ->
                    val err = e.toAppError()
                    // 403 device_limit: پیام سرور + «تماس با پشتیبانی»؛ invalid_device و بقیه: فقط پیام
                    val help = if (err.code == "device_limit") LoginUi.BotHelp.DeviceLimit else null
                    ui.update { it.copy(loading = false, error = err.message, botHelp = help) }
                }
        }
    }
}

@Composable
fun LoginScreen(onLoggedIn: () -> Unit) {
    val context = LocalContext.current
    val vm: LoginViewModel = viewModel(factory = viewModelFactory { initializer { LoginViewModel(context.repository) } })
    val s by vm.ui.collectAsStateWithLifecycle()

    Scaffold { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(32.dp))
            Image(painterResource(R.drawable.ic_logo), contentDescription = "لوگوی اعلام بار ویژه", modifier = Modifier.size(120.dp))
            Text("اعلام بار ویژه", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "بارهای اطرافتان را بر اساس نوع وسیله، خودکار ببینید.",
                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (s.step) {
                LoginUi.Step.Phone -> {
                    OutlinedTextField(
                        value = s.phone, onValueChange = vm::onPhone,
                        label = { Text("شمارهٔ موبایل") },
                        placeholder = { Text("۰۹۱۲۳۴۵۶۷۸۹") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "شمارهٔ موبایلتان را بزنید تا کد ورود برایتان بیاید. اگر در ربات بله یا تلگرام ثبت‌نام کرده‌اید، همان شماره را بزنید؛ اگر حساب ندارید، همین‌جا ساخته می‌شود.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = vm::sendCode, enabled = !s.loading && s.resendIn == 0, modifier = Modifier.fillMaxWidth()) {
                        if (s.loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Text(if (s.resendIn > 0) "دریافت کد ورود (${s.resendIn.fa()})" else "دریافت کد ورود")
                    }
                }
                LoginUi.Step.Code -> {
                    val bySms = s.sentVia == "sms"
                    val where = if (s.sentVia == "telegram") "تلگرام" else "بله"
                    Text(
                        if (bySms) "کد ورود با پیامک به شمارهٔ ${s.phone.faDigits()} فرستاده شد."
                        else "کد ورود به ربات «اعلام بار ویژه» در $where فرستاده شد.",
                        textAlign = TextAlign.Center,
                    )
                    if (bySms && s.isNew) Text(
                        "این شماره هنوز حساب ندارد؛ با وارد کردن کد، حسابتان ساخته می‌شود.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                    if (BuildConfig.DEMO_MODE) Text(
                        "نسخهٔ نمایشی: کدی فرستاده نمی‌شود؛ هر کد ۶ رقمی را بزنید.",
                        color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center,
                    ) else if (!bySms) OutlinedButton(onClick = {
                        context.openUrl(
                            s.botUsername?.let { u ->
                                if (s.sentVia == "telegram") "https://t.me/$u" else "https://ble.ir/$u"
                            } ?: if (s.sentVia == "telegram") BuildConfig.BOT_URL_TELEGRAM else BuildConfig.BOT_URL_BALE
                        )
                    }) { Text("باز کردن ربات $where") }

                    OutlinedTextField(
                        value = s.code, onValueChange = vm::onCode,
                        label = { Text("کد ورود") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LaunchedEffect(s.code) { if (s.code.length == 6 && !s.loading) vm.verify(onLoggedIn) }
                    Button(onClick = { vm.verify(onLoggedIn) }, enabled = !s.loading, modifier = Modifier.fillMaxWidth()) {
                        if (s.loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Text("ورود")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = vm::back) { Text("تغییر شماره") }
                        TextButton(onClick = vm::sendCode, enabled = s.resendIn == 0 && !s.loading) {
                            Text(if (s.resendIn > 0) "ارسال دوباره (${s.resendIn.fa()})" else "ارسال دوباره")
                        }
                    }
                }
            }

            s.error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }

            if (s.botHelp == LoginUi.BotHelp.DeviceLimit) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("سقف تعویض گوشی", fontWeight = FontWeight.Bold)
                        Text("هر حساب فقط روی یک گوشی کار می‌کند و در ۳۰ روز حداکثر ۳ گوشی متفاوت مجاز است.")
                        Button(onClick = { context.openUrl(BuildConfig.BOT_URL_BALE) }) { Text("تماس با پشتیبانی") }
                    }
                }
            } else s.botHelp?.let { help ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (help == LoginUi.BotHelp.NotRegistered) "اول در ربات ثبت‌نام کنید"
                            else "ربات را باز کنید و /start بزنید",
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (help == LoginUi.BotHelp.NotRegistered)
                                "ربات را باز کنید، /start بزنید و با دکمهٔ «ارسال شماره» شماره‌تان را بفرستید. بعد به اپ برگردید و دوباره کد بگیرید."
                            else
                                "کد ورود داخل ربات فرستاده می‌شود ولی ربات بسته شده است. ربات را باز کنید، /start بزنید و بعد دوباره کد بگیرید."
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { context.openUrl(BuildConfig.BOT_URL_BALE) }) { Text("ربات بله") }
                            OutlinedButton(onClick = { context.openUrl(BuildConfig.BOT_URL_TELEGRAM) }) { Text("ربات تلگرام") }
                        }
                    }
                }
            }
        }
    }
}
