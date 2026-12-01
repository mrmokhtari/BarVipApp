package ir.ebjame.barvip.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/** رنگ برند (از لوگو) */
val Brand = Color(0xFF5C0ABE)
val BrandLight = Color(0xFFEDE3FA)
val Amber = Color(0xFFF2A516)
val Danger = Color(0xFFC62828)

private val colors = lightColorScheme(
    primary = Brand,
    onPrimary = Color.White,
    primaryContainer = BrandLight,
    onPrimaryContainer = Color(0xFF2A0060),
    secondary = Amber,
    onSecondary = Color(0xFF2B1D00),
    error = Danger,
    background = Color(0xFFF8F6FB),
    onBackground = Color(0xFF1A1A1A),
    surface = Color.White,
    onSurface = Color(0xFF1A1A1A),
    onSurfaceVariant = Color(0xFF444444),
)

/** رابط کاربری همیشه راست‌به‌چپ است، حتی اگر زبان گوشی انگلیسی باشد. */
@Composable
fun BarVipTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}
