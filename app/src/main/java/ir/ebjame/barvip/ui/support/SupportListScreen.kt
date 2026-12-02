package ir.ebjame.barvip.ui.support

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.ebjame.barvip.data.Repository
import ir.ebjame.barvip.data.SupportTicketSummary
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.notify.Notifications
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.support.kindLabel
import ir.ebjame.barvip.support.statusLabel
import ir.ebjame.barvip.ui.BarTopBar
import ir.ebjame.barvip.ui.ErrorBox
import ir.ebjame.barvip.ui.LoadingBox
import ir.ebjame.barvip.util.faDigits
import ir.ebjame.barvip.util.timeAgo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val SUPPORT_INTRO =
    "سؤالتان را بنویسید. اول دستیار هوشمند جواب می‌دهد و اگر لازم باشد پیام به پشتیبان می‌رسد. جواب در ربات هم برایتان فرستاده می‌شود."

data class SupportListUi(
    val loading: Boolean = true,
    val items: List<SupportTicketSummary> = emptyList(),
    val unseen: Set<Long> = emptySet(),
    val error: String? = null,
    val asking: Boolean = false,
    val askError: String? = null,
    val openChat: Long? = null,
)

class SupportListViewModel(private val repo: Repository) : ViewModel() {
    val ui = MutableStateFlow(SupportListUi())

    fun load() {
        viewModelScope.launch {
            // با باز شدن فهرست، مبنای اعلان «پاسخ پشتیبانی» = last_reply_id فهرست (داخل Repository)
            repo.tickets()
                .onSuccess { list ->
                    val unseen = list.items.filter { (it.lastReplyId ?: 0) > repo.session.supportSeen(it.id) }
                        .mapTo(HashSet()) { it.id }
                    ui.update { it.copy(loading = false, items = list.items, unseen = unseen, error = null) }
                }
                .onFailure { e -> ui.update { it.copy(loading = false, error = e.toAppError().message) } }
        }
    }

    fun ask(text: String) {
        if (ui.value.asking) return
        ui.update { it.copy(asking = true, askError = null) }
        viewModelScope.launch {
            repo.askQuestion(text.trim())
                .onSuccess { t -> ui.update { it.copy(asking = false, openChat = t.id) } }
                .onFailure { e -> ui.update { it.copy(asking = false, askError = e.toAppError().message) } }
        }
    }

    fun chatOpened() = ui.update { it.copy(openChat = null) }
}

@Composable
fun SupportListScreen(onBack: () -> Unit, onOpenChat: (Long) -> Unit, startWithNewQuestion: Boolean = false) {
    val context = LocalContext.current
    val vm: SupportListViewModel = viewModel(factory = viewModelFactory { initializer { SupportListViewModel(context.repository) } })
    val s by vm.ui.collectAsStateWithLifecycle()
    var newQuestion by remember { mutableStateOf(startWithNewQuestion) }

    LifecycleResumeEffect(Unit) {
        vm.load()
        androidx.core.app.NotificationManagerCompat.from(context).cancel(Notifications.ID_SUPPORT_REPLY)
        onPauseOrDispose { }
    }
    LaunchedEffect(s.openChat) {
        s.openChat?.let { newQuestion = false; vm.chatOpened(); onOpenChat(it) }
    }

    Scaffold(topBar = { BarTopBar("پشتیبانی", onBack = onBack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Text(
                SUPPORT_INTRO,
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = { newQuestion = true }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Text("+ سؤال جدید")
            }
            Spacer(Modifier.size(8.dp))
            when {
                s.loading -> LoadingBox()
                s.error != null && s.items.isEmpty() -> ErrorBox(s.error!!, vm::load)
                s.items.isEmpty() -> Text(
                    "هنوز گفتگویی ندارید.",
                    Modifier.fillMaxWidth().padding(32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(s.items, key = { it.id }) { t ->
                        TicketRow(t, isNew = t.id in s.unseen, onClick = { onOpenChat(t.id) })
                    }
                }
            }
        }
    }

    if (newQuestion) NewQuestionDialog(
        sending = s.asking,
        error = s.askError,
        onSend = vm::ask,
        onDismiss = { newQuestion = false },
    )
}

@Composable
private fun TicketRow(t: SupportTicketSummary, isNew: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color.White, contentColor = Color(0xFF1A1A1A)),
        elevation = CardDefaults.cardElevation(1.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(kindLabel(t.kind), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (isNew) {
                    Box(Modifier.size(10.dp).background(Color(0xFFC62828), CircleShape))
                    Spacer(Modifier.width(4.dp))
                    Text("جدید", color = Color(0xFFC62828), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(8.dp))
                }
                StatusChip(t.status)
            }
            t.lastMessage?.let {
                Text(it.text.faDigits(), maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color(0xFF3D3D3D))
            }
            Text(timeAgo(t.updatedAt), style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
        }
    }
}

@Composable
fun StatusChip(status: String) {
    val (bg, fg) = when (status) {
        "open" -> Color(0xFFFFF3CD) to Color(0xFF6B4E00)
        "answered" -> Color(0xFFE6F7E6) to Color(0xFF1B5E20)
        "closed" -> Color(0xFFEDEDED) to Color(0xFF555555)
        else -> Color(0xFFEDE3FA) to Color(0xFF3F0A85)       // ai
    }
    Text(
        statusLabel(status),
        color = fg, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(bg, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}
