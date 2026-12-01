package ir.ebjame.barvip.ui.vehicle

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.ebjame.barvip.data.Repository
import ir.ebjame.barvip.data.Vehicle
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.ui.BarTopBar
import ir.ebjame.barvip.ui.ErrorBox
import ir.ebjame.barvip.ui.LoadingBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VehicleUi(
    val loading: Boolean = true,
    val items: List<Vehicle> = emptyList(),
    val selected: Int? = null,
    val saving: Boolean = false,
    val error: String? = null,
)

class VehicleViewModel(private val repo: Repository) : ViewModel() {
    val ui = MutableStateFlow(VehicleUi(selected = repo.me.value?.carTopic))

    init { load() }

    fun load() {
        ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            repo.vehicles()
                .onSuccess { list -> ui.update { it.copy(loading = false, items = list) } }
                .onFailure { e -> ui.update { it.copy(loading = false, error = e.toAppError().message) } }
        }
    }

    fun select(topic: Int) = ui.update { it.copy(selected = topic) }

    fun save(onDone: () -> Unit) {
        val topic = ui.value.selected ?: return
        ui.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            repo.setVehicle(topic)
                .onSuccess { ui.update { it.copy(saving = false) }; onDone() }
                .onFailure { e -> ui.update { it.copy(saving = false, error = e.toAppError().message) } }
        }
    }
}

@Composable
fun VehicleScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val vm: VehicleViewModel = viewModel(factory = viewModelFactory { initializer { VehicleViewModel(context.repository) } })
    val s by vm.ui.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { BarTopBar("نوع وسیله", onBack = onDone) },
        bottomBar = {
            Column(Modifier.padding(16.dp)) {
                s.error?.takeIf { s.items.isNotEmpty() }?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp))
                }
                Button(
                    onClick = { vm.save(onDone) },
                    enabled = s.selected != null && !s.saving,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (s.saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text("ذخیره")
                }
            }
        },
    ) { pad ->
        when {
            s.loading -> LoadingBox(Modifier.padding(pad))
            s.items.isEmpty() && s.error != null -> ErrorBox(s.error!!, vm::load, Modifier.padding(pad))
            else -> Column(Modifier.fillMaxSize().padding(pad)) {
                Text(
                    "بارها بر اساس نوع وسیلهٔ شما فرستاده می‌شوند.",
                    Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(s.items, key = { it.topic }) { v ->
                        val sel = v.topic == s.selected
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { vm.select(v.topic) },
                            colors = CardDefaults.cardColors(
                                containerColor = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                contentColor = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            ),
                            elevation = CardDefaults.cardElevation(2.dp),
                        ) {
                            Text(
                                v.name,
                                Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 8.dp),
                                textAlign = TextAlign.Center,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
}
