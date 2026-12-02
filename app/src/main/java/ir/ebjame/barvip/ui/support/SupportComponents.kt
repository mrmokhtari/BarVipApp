package ir.ebjame.barvip.ui.support

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ir.ebjame.barvip.support.SUPPORT_MAX_CHARS
import ir.ebjame.barvip.support.isFraudTextEnough
import ir.ebjame.barvip.util.fa

/** شمارندهٔ حروف «۱۲۳/۱۰۰۰» */
@Composable
fun CharCounter(length: Int) {
    Text(
        "${length.fa()}/${SUPPORT_MAX_CHARS.fa()}",
        style = MaterialTheme.typography.bodySmall,
        color = if (length > SUPPORT_MAX_CHARS) Color(0xFFC62828) else Color(0xFF666666),
    )
}

/** «+ سؤال جدید»: کادر متن با سقف ۱۰۰۰ حرف → POST support/tickets با kind=question */
@Composable
fun NewQuestionDialog(sending: Boolean, error: String?, onSend: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text("سؤال جدید") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(SUPPORT_INTRO, style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(SUPPORT_MAX_CHARS) },
                    placeholder = { Text("مثلاً: چطور بار بگیرم؟") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    enabled = !sending,
                )
                CharCounter(text.length)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSend(text) }, enabled = !sending && text.isNotBlank()) {
                if (sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("ارسال")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !sending) { Text("انصراف") } },
    )
}

/**
 * محتوای bottom sheet «⛔ گزارش کلاهبرداری» روی یک بار.
 * خود شماره هیچ‌جا نمایش داده یا فرستاده نمی‌شود؛ فقط «شمارهٔ ۱»، «شمارهٔ ۲» (phone_index).
 */
@Composable
fun FraudReportContent(
    phoneCount: Int,
    initialIndex: Int,
    sending: Boolean,
    error: String?,
    onSend: (index: Int, text: String) -> Unit,
) {
    var index by rememberSaveable { mutableStateOf(initialIndex.coerceAtLeast(1)) }
    var text by rememberSaveable { mutableStateOf("") }
    val enough = isFraudTextEnough(text)
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("⛔ گزارش کلاهبرداری", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (phoneCount > 1) {
            Text("کدام شماره؟")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in 1..phoneCount) {
                    FilterChip(selected = index == i, onClick = { index = i }, label = { Text("شمارهٔ ${i.fa()}") }, enabled = !sending)
                }
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(SUPPORT_MAX_CHARS) },
            label = { Text("چه اتفاقی افتاد؟") },
            placeholder = { Text("مثلاً: قبل از بارگیری پول خواست / آدرس اشتباه داد / بار وجود نداشت", color = Color(0xFF888888)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
            enabled = !sending,
            isError = error != null,
        )
        Row { CharCounter(text.length) }
        if (text.isNotBlank() && !enough) {
            Text("لطفاً کمی بیشتر توضیح دهید (چند کلمه).", color = Color(0xFF666666), style = MaterialTheme.typography.bodySmall)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = { onSend(index, text.trim()) },
            enabled = enough && !sending,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828), contentColor = Color.White),
        ) {
            if (sending) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
            else Text("ارسال گزارش", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(24.dp))
    }
}
