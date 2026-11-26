package mr.supnum.muacscan.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * MUAC-Scan visual identity.
 * - Deep "health" green as the brand colour, a warm sand background (less glare in sunlight than
 *   pure white, still ≥ 15:1 contrast with the text), white cards.
 * - The three MUAC tape colours (red / yellow / green) are reserved for meaning: the WHO classes,
 *   the capture frame, and the tape motif.
 * - Every text ≥ 18 sp by default, touch targets ≥ 56 dp (§3).
 */
object Brand {
    val Green = Color(0xFF0B5D3B)
    val GreenDark = Color(0xFF063D27)
    val GreenMid = Color(0xFF13804F)
    val GreenSoft = Color(0xFFDCEFE3)
    val Sand = Color(0xFFF7F3EA)
    val SandDeep = Color(0xFFEDE5D3)
    val Saffron = Color(0xFFE8A33D)
    val Ink = Color(0xFF14181B)
    val InkSoft = Color(0xFF3D454C)
    val Line = Color(0xFFD9D2C3)

    // WHO MUAC tape colours.
    val TapeRed = Color(0xFFC62828)
    val TapeYellow = Color(0xFFF9B820)
    val TapeGreen = Color(0xFF2E7D32)
}

private val Scheme = lightColorScheme(
    primary = Brand.Green,
    onPrimary = Color.White,
    primaryContainer = Brand.GreenSoft,
    onPrimaryContainer = Brand.GreenDark,
    secondary = Brand.Saffron,
    onSecondary = Brand.Ink,
    secondaryContainer = Color(0xFFFBE7C4),
    onSecondaryContainer = Brand.Ink,
    tertiary = Brand.GreenMid,
    onTertiary = Color.White,
    background = Brand.Sand,
    onBackground = Brand.Ink,
    surface = Color.White,
    onSurface = Brand.Ink,
    surfaceVariant = Brand.SandDeep,
    onSurfaceVariant = Brand.InkSoft,
    surfaceContainer = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color(0xFFFFFDF8),
    outline = Brand.InkSoft,
    outlineVariant = Brand.Line,
    error = Color(0xFFB3261E),
    onError = Color.White,
)

/** No default style below 18 sp; strong headings. */
private val Type = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Black),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 32.sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, fontSize = 28.sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 24.sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
        bodyLarge = t.bodyLarge.copy(fontSize = 20.sp, lineHeight = 28.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 18.sp, lineHeight = 26.sp),
        bodySmall = t.bodySmall.copy(fontSize = 18.sp, lineHeight = 24.sp),
        labelLarge = t.labelLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
        labelMedium = t.labelMedium.copy(fontSize = 18.sp),
        labelSmall = t.labelSmall.copy(fontSize = 18.sp),
    )
}

private val Shape = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun MuacScanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Type, shapes = Shape, content = content)
}
