package mr.supnum.muacscan.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** High-contrast light scheme, readable in sunlight (spec §3). Expanded in T6.1. */
private val HighContrast = lightColorScheme(
    primary = Color(0xFF0B5D3B),
    onPrimary = Color.White,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color.White,
    onSurface = Color.Black,
)

@Composable
fun MuacScanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = HighContrast, content = content)
}
