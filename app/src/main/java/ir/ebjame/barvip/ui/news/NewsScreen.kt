package ir.ebjame.barvip.ui.news

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.ebjame.barvip.data.NewsItem
import ir.ebjame.barvip.data.Repository
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.notify.Notifications
import ir.ebjame.barvip.repository
import ir.ebjame.barvip.ui.BarTopBar
import ir.ebjame.barvip.ui.ErrorBox
import ir.ebjame.barvip.ui.LoadingBox
import ir.ebjame.barvip.ui.openUrl
import ir.ebjame.barvip.util.timeAgo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val NEWS_PAGE = 20

data class NewsUi(
    val loading: Boolean = true,
    val items: List<NewsItem> = emptyList(),
    val error: String? = null,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    /** id هایی که از آخرین بازدید تازه‌اند (برچسب «جدید») */
    val fresh: Set<Long> = emptySet(),
    val signingUp: Long? = null,
    val message: String? = null,
)

class NewsViewModel(private val repo: Repository) : ViewModel() {
    val ui = MutableStateFlow(NewsUi())

    fun load() {
        viewModelScope.launch {
            val seenBefore = repo.session.newsSeenId.value
            repo.news(null)
                .onSuccess { list ->
                    val fresh = list.items.filter { it.id > seenBefore }.mapTo(HashSet()) { it.id }
                    ui.update { it.copy(loading = false, items = list.items, error = null, hasMore = list.items.size >= NEWS_PAGE, fresh = it.fresh + fresh) }
                    list.items.maxOfOrNull { it.id }?.let(repo::markNewsSeen)
                }
                .onFailure { e -> ui.update { it.copy(loading = false, error = e.toAppError().message) } }
        }
    }

    fun more() {
        val s = ui.value
        if (s.loadingMore || !s.hasMore) return
        val before = s.items.minOfOrNull { it.id } ?: return
        ui.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            repo.news(before)
                .onSuccess { list -> ui.update { it.copy(loadingMore = false, items = it.items + list.items, hasMore = list.items.size >= NEWS_PAGE) } }
                .onFailure { e -> ui.update { it.copy(loadingMore = false, message = e.toAppError().message) } }
        }
    }

    fun signup(id: Long) {
        if (ui.value.signingUp != null) return
        ui.update { it.copy(signingUp = id) }
        viewModelScope.launch {
            repo.newsSignup(id)
                .onSuccess { r ->
                    ui.update { s ->
                        s.copy(signingUp = null, message = r.message ?: "ثبت‌نام شما انجام شد.",
                            items = s.items.map { if (it.id == id) it.copy(signedUp = true) else it })
                    }
                }
                .onFailure { e -> ui.update { it.copy(signingUp = null, message = e.toAppError().message) } }
        }
    }

    fun messageShown() = ui.update { it.copy(message = null) }
}

@Composable
fun NewsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = context.repository
    val vm: NewsViewModel = viewModel(factory = viewModelFactory { initializer { NewsViewModel(repo) } })
    val s by vm.ui.collectAsStateWithLifecycle()

    LifecycleResumeEffect(Unit) {
        vm.load()
        androidx.core.app.NotificationManagerCompat.from(context).cancel(Notifications.ID_NEWS)
        onPauseOrDispose { }
    }

    s.message?.let { msg ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = vm::messageShown,
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = vm::messageShown) { Text("باشه") } },
        )
    }

    Scaffold(topBar = { BarTopBar("اخبار و اطلاعیه‌ها", onBack = onBack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            when {
                s.loading -> LoadingBox()
                s.error != null && s.items.isEmpty() -> ErrorBox(s.error!!, vm::load)
                s.items.isEmpty() -> Text(
                    "فعلاً اطلاعیه‌ای نیست. خبرها و اطلاعیه‌های «اعلام بار ویژه» اینجا نشان داده می‌شوند.",
                    Modifier.fillMaxWidth().padding(32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(s.items, key = { it.id }) { item ->
                        NewsCard(
                            item = item,
                            fresh = item.id in s.fresh,
                            signingUp = s.signingUp == item.id,
                            loadImage = { repo.newsImage(item.id).getOrNull() },
                            onButton = { url -> context.openUrl(url) },
                            onSignup = { vm.signup(item.id) },
                        )
                    }
                    if (s.hasMore) item {
                        OutlinedButton(onClick = vm::more, enabled = !s.loadingMore, modifier = Modifier.fillMaxWidth()) {
                            Text(if (s.loadingMore) "در حال دریافت…" else "اطلاعیه‌های قبلی")
                        }
                    }
                }
            }
        }
    }
}

/** فقط لینک http/https باز می‌شود. */
fun safeNewsUrl(url: String?): String? = url?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

@Composable
private fun NewsCard(
    item: NewsItem,
    fresh: Boolean,
    signingUp: Boolean,
    loadImage: suspend () -> ByteArray?,
    onButton: (String) -> Unit,
    onSignup: () -> Unit,
) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row {
                Text(
                    timeAgo(item.publishedAt),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (fresh) Text("● جدید", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
            if (item.imageUrl != null) {
                val bmp by produceState<ImageBitmap?>(null, item.id) {
                    value = withContext(Dispatchers.Default) {
                        loadImage()?.let { b -> runCatching { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }.getOrNull() }
                    }
                }
                bmp?.let {
                    Image(it, contentDescription = null, contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)))
                }
            }
            if (item.text.isNotBlank()) SelectionContainer { Text(item.text, style = MaterialTheme.typography.bodyLarge) }
            if (item.imageUrl == null && (item.kind == "video" || item.kind == "document")) Text(
                if (item.kind == "video") "🎬 ویدیوی این اطلاعیه در ربات «اعلام بار ویژه» فرستاده شده است."
                else "📎 فایل این اطلاعیه در ربات «اعلام بار ویژه» فرستاده شده است.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val url = safeNewsUrl(item.buttonUrl)
            if (url != null || item.signupText != null) {
                Spacer(Modifier.padding(top = 2.dp))
                if (url != null) Button(onClick = { onButton(url) }, modifier = Modifier.fillMaxWidth()) {
                    Text(item.buttonText?.takeIf { it.isNotBlank() } ?: "اطلاعات بیشتر")
                }
                if (item.signupText != null) {
                    if (item.signedUp) Text("✅ ثبت‌نام کرده‌اید؛ همکاران ما با شما تماس می‌گیرند.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    else OutlinedButton(onClick = onSignup, enabled = !signingUp, modifier = Modifier.fillMaxWidth()) {
                        Text(if (signingUp) "در حال ثبت…" else item.signupText)
                    }
                }
            }
        }
    }
}
