package ir.ebjame.barvip.ui.support

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.ebjame.barvip.data.Repository
import ir.ebjame.barvip.data.SupportMessage
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.support.ChatThread
import ir.ebjame.barvip.support.STATUS_CLOSED
import ir.ebjame.barvip.support.SUPPORT_MAX_CHARS
import ir.ebjame.barvip.support.canCompose
import ir.ebjame.barvip.support.canSend
import ir.ebjame.barvip.support.kindLabel
import ir.ebjame.barvip.support.pollDelayMs
import ir.ebjame.barvip.ui.BarTopBar
import ir.ebjame.barvip.ui.ErrorBox
import ir.ebjame.barvip.ui.LoadingBox
import ir.ebjame.barvip.util.faDigits
import ir.ebjame.barvip.util.timeAgo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatUi(
    val loading: Boolean = true,
    val kind: String = "question",
    val status: String? = null,
    val waitingReply: Boolean = false,
    val messages: List<SupportMessage> = emptyList(),
    val input: String = "",
    val sending: Boolean = false,
    val inputError: String? = null,
    val error: String? = null,
    val notFound: Boolean = false,
    val asking: Boolean = false,
    val askError: String? = null,
    val openChat: Long? = null,
)

class SupportChatViewModel(private val repo: Repository, private val ticketId: Long) : ViewModel() {
    val ui = MutableStateFlow(ChatUi())
    private val thread = ChatThread { since -> repo.ticket(ticketId, since) }
    private var lastLocalSendMs: Long? = null

    init { viewModelScope.launch { poll() } }

    private fun publish() {
        val t = thread.ticket
        ui.update {
            it.copy(
                loading = false,
                kind = t?.kind ?: it.kind,
                status = t?.status ?: it.status,
                waitingReply = t?.waitingReply ?: false,
                messages = thread.messages,
            )
        }
        thread.lastId?.let { repo.session.markSupportSeen(ticketId, it) }
    }

    suspend fun poll() {
        thread.poll()
            .onSuccess { publish() }
            .onFailure { e ->
                val err = e.toAppError()
                ui.update {
                    it.copy(loading = false, notFound = err.code == "ticket_not_found",
                        error = if (it.messages.isEmpty()) err.message else it.error)
                }
            }
    }

    /** هر ۵ ثانیه تا ۲ دقیقه بعد از آخرین پیام راننده، بعد هر ۳۰ ثانیه؛ فقط وقتی صفحه باز است. */
    suspend fun pollLoop() {
        while (true) {
            val serverUserMs = thread.lastUserMessageAt?.times(1000)
            val lastUser = listOfNotNull(serverUserMs, lastLocalSendMs).maxOrNull()
            delay(pollDelayMs(System.currentTimeMillis(), lastUser))
            if (ui.value.notFound) return
            poll()
        }
    }

    fun retry() { ui.update { it.copy(loading = true, error = null) }; viewModelScope.launch { poll() } }

    fun onInput(v: String) = ui.update { it.copy(input = v.take(SUPPORT_MAX_CHARS), inputError = null) }

    fun send() {
        val s = ui.value
        if (!canSend(s.input, s.status, s.sending)) return
        ui.update { it.copy(sending = true, inputError = null, error = null) }
        viewModelScope.launch {
            repo.sendSupportMessage(ticketId, s.input.trim())
                .onSuccess { t ->
                    lastLocalSendMs = System.currentTimeMillis()
                    thread.apply(t); publish()
                    ui.update { it.copy(sending = false, input = "") }
                }
                .onFailure { e ->
                    val err = e.toAppError()
                    ui.update {
                        when (err.code) {
                            "ticket_closed" -> it.copy(sending = false, status = STATUS_CLOSED)
                            "invalid_text" -> it.copy(sending = false, inputError = err.message)
                            else -> it.copy(sending = false, error = err.message)
                        }
                    }
                }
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

private val UserBubble = Color(0xFFE3F2FD)
private val AiBubble = Color(0xFFF1F1F1)
private val AdminBubble = Color(0xFFE6F7E6)
private val Ink = Color(0xFF1A1A1A)

@Composable
fun SupportChatScreen(ticketId: Long, onBack: () -> Unit, onOpenChat: (Long) -> Unit) {
    val context = LocalContext.current
    val vm: SupportChatViewModel = viewModel(
        key = "chat-$ticketId",
        factory = viewModelFactory { initializer { SupportChatViewModel(context.repository, ticketId) } },
    )
    val s by vm.ui.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.pollLoop() } }

    var newQuestion by remember { mutableStateOf(false) }
    LaunchedEffect(s.openChat) { s.openChat?.let { newQuestion = false; vm.chatOpened(); onOpenChat(it) } }

    val listState = rememberLazyListState()
    LaunchedEffect(s.messages.size, s.waitingReply) {
        val count = s.messages.size + (if (s.waitingReply) 1 else 0)
        if (count > 0) listState.animateScrollToItem(count)
    }

    Scaffold(topBar = { BarTopBar(kindLabel(s.kind), onBack = onBack, actions = { s.status?.let { StatusChip(it) } }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
            when {
                s.loading -> LoadingBox(Modifier.weight(1f))
                s.messages.isEmpty() && s.error != null -> ErrorBox(s.error!!, onRetry = vm::retry, modifier = Modifier.weight(1f))
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Text(SUPPORT_INTRO, style = MaterialTheme.typography.bodySmall, color = Color(0xFF777777))
                    }
                    items(s.messages, key = { it.id }) { m -> Bubble(m) }
                    if (s.waitingReply) item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(6.dp))
                            Text("در حال پاسخ…", color = Color(0xFF666666))
                        }
                    }
                }
            }
            HorizontalDivider()
            s.error?.takeIf { s.messages.isNotEmpty() }?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
            if (s.status == STATUS_CLOSED) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("این گفتگو بسته شده.", color = Ink, fontWeight = FontWeight.Bold)
                    Button(onClick = { newQuestion = true }, modifier = Modifier.fillMaxWidth()) { Text("گفتگوی جدید") }
                }
            } else {
                Composer(
                    text = s.input,
                    enabled = canCompose(s.status, s.sending),
                    sendEnabled = canSend(s.input, s.status, s.sending),
                    sending = s.sending,
                    error = s.inputError,
                    onChange = vm::onInput,
                    onSend = vm::send,
                )
            }
        }
    }

    if (newQuestion) NewQuestionDialog(sending = s.asking, error = s.askError, onSend = vm::ask, onDismiss = { newQuestion = false })
}

@Composable
private fun Bubble(m: SupportMessage) {
    val mine = m.role == "user"
    // در چیدمان راست‌به‌چپ، Start یعنی سمت راست: پیام راننده راست، دستیار و پشتیبانی چپ
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.Start else Alignment.End) {
        if (!mine) Text(
            if (m.role == "admin") "👤 پشتیبانی" else "🤖 دستیار",
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
            color = if (m.role == "admin") Color(0xFF1B5E20) else Color(0xFF555555),
        )
        Column(
            Modifier.widthIn(max = 300.dp)
                .background(
                    when (m.role) { "user" -> UserBubble; "admin" -> AdminBubble; else -> AiBubble },
                    RoundedCornerShape(14.dp),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(m.text.faDigits(), color = Ink)
            Text(timeAgo(m.createdAt), style = MaterialTheme.typography.labelSmall, color = Color(0xFF777777))
        }
    }
}

@Composable
private fun Composer(
    text: String,
    enabled: Boolean,
    sendEnabled: Boolean,
    sending: Boolean,
    error: String?,
    onChange: (String) -> Unit,
    onSend: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = onChange,
                enabled = enabled,
                placeholder = { Text("پیامتان را بنویسید…") },
                modifier = Modifier.weight(1f).heightIn(min = 56.dp, max = 160.dp),
                isError = error != null,
            )
            IconButton(onClick = onSend, enabled = sendEnabled) {
                if (sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "ارسال")
            }
        }
        Row {
            CharCounter(text.length)
            error?.let { Spacer(Modifier.size(8.dp)); Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
