package app.ratecal.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Night = darkColorScheme(
    primary = Color(0xFFF4F6F8),
    onPrimary = Color(0xFF12141A),
    primaryContainer = Color(0xFF2A2E38),
    onPrimaryContainer = Color(0xFFF4F6F8),
    secondary = Color(0xFF8EB4FF),
    onSecondary = Color(0xFF101218),
    background = Color(0xFF0B0D12),
    onBackground = Color(0xFFE8EAED),
    surface = Color(0xFF171A21),
    onSurface = Color(0xFFE8EAED),
    surfaceVariant = Color(0xFF23262E),
    onSurfaceVariant = Color(0xFF9AA0A6),
    outline = Color(0xFF343844),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

object WidgetPalette {
    val stageTop = Color(0xFF071525)
    val stageMid = Color(0xFF16384C)
    val stageBottom = Color(0xFF0B2433)
    val scrim = Color(0x4A0C1824)
    val text = Color(0xFFFFFFFF)
    val weekend = Color(0xFFFF4D4D)
    val up = Color(0xFF34C759)
    val down = Color(0xFFFF3B30)
    val shadow = Color(0xC0000000)
    val today = Color(0x59DDE7F2)
}

@Composable
fun RateCalTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Night,
        content = content,
    )
}
