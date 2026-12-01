package ir.ebjame.barvip.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

val Green = Color(0xFF0B5D4B)
val GreenLight = Color(0xFFD7EFE7)
val Amber = Color(0xFFF2A516)
val Danger = Color(0xFFC62828)

private val colors = lightColorScheme(
    primary = Green,
    onPrimary = Color.White,
    primaryContainer = GreenLight,
    onPrimaryContainer = Color(0xFF00382C),
    secondary = Amber,
    onSecondary = Color(0xFF2B1D00),
    error = Danger,
    background = Color(0xFFF7F8F7),
    surface = Color.White,
)

/** رابط کاربری همیشه راست‌به‌چپ است، حتی اگر زبان گوشی انگلیسی باشد. */
@Composable
fun BarVipTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}
