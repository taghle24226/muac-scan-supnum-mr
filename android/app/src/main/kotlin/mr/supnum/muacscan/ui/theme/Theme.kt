package mr.supnum.muacscan.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

/**
 * High-contrast light scheme, readable in sunlight (§3): black text on white, dark green primary
 * (contrast ≥ 7:1 with white text), strong red for errors.
 */
private val HighContrast = lightColorScheme(
    primary = Color(0xFF0B5D3B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8E6C9),
    onPrimaryContainer = Color.Black,
    secondary = Color(0xFF1A237E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC5CAE9),
    onSecondaryContainer = Color.Black,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color.White,
    onSurface = Color.Black,
    onSurfaceVariant = Color(0xFF212121),
    outline = Color(0xFF424242),
    error = Color(0xFFB71C1C),
    onError = Color.White,
)

/** No default text style below 18 sp (§3 accessibility). */
private val Large = Typography().let { t ->
    t.copy(
        bodySmall = t.bodySmall.copy(fontSize = 18.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 18.sp),
        bodyLarge = t.bodyLarge.copy(fontSize = 20.sp),
        labelSmall = t.labelSmall.copy(fontSize = 18.sp),
        labelMedium = t.labelMedium.copy(fontSize = 18.sp),
        labelLarge = t.labelLarge.copy(fontSize = 20.sp),
        titleSmall = t.titleSmall.copy(fontSize = 20.sp),
        titleMedium = t.titleMedium.copy(fontSize = 22.sp),
    )
}

@Composable
fun MuacScanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = HighContrast, typography = Large, content = content)
}
