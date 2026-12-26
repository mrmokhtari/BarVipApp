package ir.ebjame.barvip.ui.destination

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import ir.ebjame.barvip.data.Destination
import ir.ebjame.barvip.data.Place
import ir.ebjame.barvip.data.Repository
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.ui.BarTopBar
import ir.ebjame.barvip.ui.ErrorBox
import ir.ebjame.barvip.ui.LoadingBox
import ir.ebjame.barvip.util.fa
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val DEFAULT_RADIUS_KM = 100

data class DestUi(
    val loading: Boolean = true,
    val error: String? = null,
    val items: List<Destination> = emptyList(),
    val max: Int = 3,
    val radiusOptions: List<Int> = listOf(50, 100, 150),
    val saving: Boolean = false,
    val message: String? = null,
    /** حالت جست‌وجو برای افزودن مقصد */
    val adding: Boolean = false,
    val query: String = "",
    val searching: Boolean = false,
    val results: List<Place> = emptyList(),
)

/** شهر را به مقصد (با شعاع پیش‌فرض) و استان را به مقصد استانی تبدیل می‌کند. */
fun Place.toDestination(radiusKm: Int = DEFAULT_RADIUS_KM) =
    if (kind == "province") Destination(kind = "province", name = name, code = code)
    else Destination(kind = "city", name = name, lat = lat, lon = lon, radiusKm = radiusKm)

/** همان مقصد است؟ (برای جلوگیری از افزودن تکراری) */
fun Destination.sameAs(o: Destination) =
    kind == o.kind && if (kind == "province") code == o.code else name.replace(" ", "") == o.name.replace(" ", "")

class DestinationViewModel(private val repo: Repository) : ViewModel() {
    val ui = MutableStateFlow(DestUi())
    private var searchJob: Job? = null

    init { load() }

    fun load() {
        ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            repo.destinations()
                .onSuccess { d -> ui.update { it.copy(loading = false, items = d.items, max = d.max, radiusOptions = d.radiusOptions) } }
                .onFailure { e -> ui.update { it.copy(loading = false, error = e.toAppError().message) } }
        }
    }

    /** هر تغییر همان لحظه ذخیره می‌شود (PUT کل فهرست). */
    private fun save(items: List<Destination>, done: String? = null) {
        val before = ui.value.items
        ui.update { it.copy(items = items, saving = true) }
        viewModelScope.launch {
            repo.setDestinations(items)
                .onSuccess { d -> ui.update { it.copy(saving = false, items = d.items, message = done) } }
                .onFailure { e -> ui.update { it.copy(saving = false, items = before, message = e.toAppError().message) } }
        }
    }

    fun remove(d: Destination) = save(ui.value.items.filterNot { it.sameAs(d) })

    fun setRadius(d: Destination, r: Int) =
        save(ui.value.items.map { if (it.sameAs(d)) it.copy(radiusKm = r) else it })

    fun startAdding() {
        ui.update { it.copy(adding = true, query = "", results = emptyList()) }
        search("")
    }

    fun cancelAdding() = ui.update { it.copy(adding = false, query = "", results = emptyList()) }

    fun search(q: String) {
        ui.update { it.copy(query = q) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(if (q.isBlank()) 0 else 350)
            ui.update { it.copy(searching = true) }
            repo.places(q.trim())
                .onSuccess { r -> ui.update { it.copy(searching = false, results = r.items) } }
                .onFailure { e -> ui.update { it.copy(searching = false, message = e.toAppError().message) } }
        }
    }

    fun add(p: Place) {
        val s = ui.value
        val d = p.toDestination()
        ui.update { it.copy(adding = false, query = "", results = emptyList()) }
        if (s.items.any { it.sameAs(d) }) return
        if (s.items.size >= s.max) {
            ui.update { it.copy(message = "حداکثر ${s.max.fa()} مقصد می‌شود انتخاب کرد؛ اول یکی را حذف کنید.") }
            return
        }
        save(s.items + d, "«${d.name}» اضافه شد. بارهایی که به این مقصد می‌روند در تب «به مقصد من» می‌آیند.")
    }

    fun messageShown() = ui.update { it.copy(message = null) }
}

@Composable
fun DestinationScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val vm: DestinationViewModel = viewModel(factory = viewModelFactory { initializer { DestinationViewModel(context.repository) } })
    val s by vm.ui.collectAsStateWithLifecycle()

    s.message?.let { msg ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = vm::messageShown,
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = vm::messageShown) { Text("باشه") } },
        )
    }

    Scaffold(topBar = {
        BarTopBar(if (s.adding) "افزودن مقصد" else "مقصد دلخواه", onBack = { if (s.adding) vm.cancelAdding() else onBack() })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            when {
                s.loading -> LoadingBox()
                s.error != null -> ErrorBox(s.error!!, vm::load)
                s.adding -> SearchPane(s, vm)
                else -> ListPane(s, vm)
            }
        }
    }
}

@Composable
private fun ListPane(s: DestUi, vm: DestinationViewModel) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(
                "مبدأ همیشه موقعیت خود شماست. تا ${s.max.fa()} مقصد (شهر یا استان) انتخاب کنید تا بارهایی که به آن‌جا می‌روند " +
                    "جدا در تب «به مقصد من» بیایند و اعلان بار تازه فقط برای همین‌ها بیاید.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (s.items.isEmpty()) item {
            Text("هنوز مقصدی انتخاب نکرده‌اید؛ الان همهٔ بارهای اطراف را می‌بینید.", Modifier.padding(vertical = 8.dp), fontWeight = FontWeight.Bold)
        }
        items(s.items, key = { it.kind + (it.code ?: it.name) }) { d ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🎯 " + d.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { vm.remove(d) }, enabled = !s.saving) { Text("حذف") }
                    }
                    if (d.kind == "province") {
                        Text("همهٔ شهرهای این استان", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text("بارهایی که مقصدشان تا این فاصله از «${d.name}» است:", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (r in s.radiusOptions) FilterChip(
                                selected = (d.radiusKm ?: DEFAULT_RADIUS_KM) == r,
                                onClick = { if ((d.radiusKm ?: DEFAULT_RADIUS_KM) != r) vm.setRadius(d, r) },
                                enabled = !s.saving,
                                label = { Text("${r.fa()} کیلومتر") },
                            )
                        }
                    }
                }
            }
        }
        if (s.items.size < s.max) item {
            Button(onClick = vm::startAdding, enabled = !s.saving, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.items.isEmpty()) "➕ انتخاب مقصد" else "➕ افزودن مقصد دیگر")
            }
        }
    }
}

@Composable
private fun SearchPane(s: DestUi, vm: DestinationViewModel) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = s.query,
            onValueChange = vm::search,
            label = { Text("نام شهر یا استان") },
            placeholder = { Text("مثلاً مشهد یا خراسان") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        )
        if (s.query.isBlank()) Text("مقصدهای پرتکرار:", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (s.searching && s.results.isEmpty()) LoadingBox()
        else if (s.results.isEmpty() && s.query.isNotBlank()) Text("چیزی پیدا نشد؛ نام دیگری امتحان کنید.", Modifier.padding(vertical = 16.dp))
        LazyColumn {
            items(s.results, key = { it.kind + (it.code ?: it.name) }) { p ->
                Column(Modifier.fillMaxWidth().clickable { vm.add(p) }.padding(vertical = 12.dp)) {
                    Text(if (p.kind == "province") "🗺️ " + p.name else "📍 " + p.name, fontWeight = FontWeight.Bold)
                    Text(
                        if (p.kind == "province") "همهٔ شهرهای استان" else "استان ${p.province.orEmpty()} — تا ${DEFAULT_RADIUS_KM.fa()} کیلومتری (بعداً قابل تغییر)",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
            }
        }
    }
}
