package mr.supnum.muacscan.ui.design

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mr.supnum.muacscan.R
import mr.supnum.muacscan.ui.theme.Brand

/** Signature motif: the WHO MUAC tape (red | yellow | green) with millimetre ticks. */
@Composable
fun TapeStripe(modifier: Modifier = Modifier, height: Dp = 10.dp, ticks: Boolean = true) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val w = size.width
        drawRect(Brand.TapeRed, size = Size(w * 0.30f, size.height))
        drawRect(Brand.TapeYellow, topLeft = Offset(w * 0.30f, 0f), size = Size(w * 0.22f, size.height))
        drawRect(Brand.TapeGreen, topLeft = Offset(w * 0.52f, 0f), size = Size(w * 0.48f, size.height))
        if (ticks) {
            val n = 40
            for (i in 1 until n) {
                val x = w * i / n
                val h = if (i % 5 == 0) size.height * 0.75f else size.height * 0.4f
                drawLine(Color.White.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, h), strokeWidth = 2f)
            }
        }
    }
}

/** Pictogram inside a soft circle. */
@Composable
fun PictCircle(pict: Int, size: Dp = 56.dp, background: Color = Brand.GreenSoft, tint: Color = Brand.Green) {
    Box(Modifier.size(size).clip(CircleShape).background(background), contentAlignment = Alignment.Center) {
        Icon(painterResource(pict), contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.62f))
    }
}

/**
 * Green gradient header with rounded bottom corners and the tape motif. Optional back arrow
 * (mirrored in Arabic) and a row of pills / extra content.
 */
@Composable
fun HeroHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backLabel: String? = null,
    pict: Int? = null,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
            .background(Brush.linearGradient(listOf(Brand.GreenDark, Brand.Green, Brand.GreenMid)))
            .statusBarsPadding(),
    ) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(onClick = onBack, modifier = Modifier.size(56.dp).semantics { if (backLabel != null) contentDescription = backLabel }) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = backLabel, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.headlineMedium, color = Color.White)
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.88f))
                }
                if (pict != null) PictCircle(pict, 64.dp, Color.White.copy(alpha = 0.16f), Color.White)
            }
            extra()
        }
        TapeStripe(height = 8.dp)
    }
}

/**
 * Standard screen: hero header + scrollable content on the sand background, optional sticky
 * bottom area for the main actions (always reachable with one thumb).
 */
@Composable
fun ScreenScaffold(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backLabel: String? = null,
    pict: Int? = null,
    headerExtra: @Composable ColumnScope.() -> Unit = {},
    bottomBar: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        HeroHeader(title, subtitle, onBack, backLabel, pict, headerExtra)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) { content() }
        if (bottomBar != null) {
            Surface(color = MaterialTheme.colorScheme.background, shadowElevation = 12.dp) {
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) { bottomBar() }
            }
        } else {
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

/** White rounded card with an optional title and pictogram. */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    pict: Int? = null,
    accent: Color = Brand.Green,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, Brand.Line),
        shadowElevation = 2.dp,
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (pict != null) PictCircle(pict, 44.dp, accent.copy(alpha = 0.12f), accent)
                    Text(title, style = MaterialTheme.typography.titleLarge)
                }
            }
            content()
        }
    }
}

/** Large tappable tile: pictogram, title, subtitle, chevron. */
@Composable
fun ActionTile(
    pict: Int,
    title: String,
    subtitle: String? = null,
    emphasized: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = if (emphasized) Brand.Green else MaterialTheme.colorScheme.surface
    val fg = if (emphasized) Color.White else Brand.Ink
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = if (emphasized) 112.dp else 84.dp),
        shape = MaterialTheme.shapes.large,
        color = bg,
        border = if (emphasized) null else BorderStroke(1.dp, Brand.Line),
        shadowElevation = if (emphasized) 8.dp else 2.dp,
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            PictCircle(
                pict, if (emphasized) 68.dp else 56.dp,
                if (emphasized) Color.White.copy(alpha = 0.18f) else Brand.GreenSoft,
                if (emphasized) Color.White else Brand.Green,
            )
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(title, style = if (emphasized) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge, color = fg)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.85f))
            }
            Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = fg.copy(alpha = 0.8f), modifier = Modifier.size(30.dp))
        }
    }
}

/** Small rounded label. */
@Composable
fun Pill(text: String, container: Color, content: Color, modifier: Modifier = Modifier, pict: Int? = null) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(container).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (pict != null) Icon(painterResource(pict), contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
        Text(text, color = content, style = MaterialTheme.typography.titleSmall)
    }
}

/** Big selectable choice (language, sex, mode…): ≥ 56 dp, clear selected state. */
@Composable
fun Choice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) Brand.Green else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (selected) 0.dp else 1.5.dp, if (selected) Brand.Green else Brand.Line),
        shadowElevation = if (selected) 4.dp else 0.dp,
    ) {
        Box(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
            Text(
                (if (selected) "✓ " else "") + label,
                color = if (selected) Color.White else Brand.Ink,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Row of [Choice] that wraps on small screens. */
@Composable
fun ChoiceRow(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

/** Progress through the measurement steps (E2 … E7). */
@Composable
fun StepDots(current: Int, total: Int, onDark: Boolean = true) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until total) {
            val active = i == current
            val done = i < current
            Box(
                Modifier.height(8.dp).width(if (active) 28.dp else 8.dp).clip(RoundedCornerShape(4.dp)).background(
                    when {
                        onDark && (active || done) -> Color.White
                        onDark -> Color.White.copy(alpha = 0.35f)
                        active || done -> Brand.Green
                        else -> Brand.Line
                    },
                ),
            )
        }
    }
}

/**
 * The MUAC result drawn as the WHO tape: 95–155 mm, red < 115, yellow 115–125, green ≥ 125.
 * An animated pointer marks the measurement and a translucent band shows ± its uncertainty.
 * Drawn left-to-right in both languages (it is a physical tape scale).
 */
@Composable
fun MuacGauge(valueMm: Double, sigmaMm: Double, modifier: Modifier = Modifier, minMm: Double = 95.0, maxMm: Double = 155.0) {
    val target = ((valueMm.coerceIn(minMm, maxMm) - minMm) / (maxMm - minMm)).toFloat()
    val pos by animateFloatAsState(target, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessVeryLow), label = "gauge")
    Box(modifier) {
        androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                val top = 34f.dp.toPx()
                val barH = 30.dp.toPx()
                val w = size.width
                fun x(mm: Double) = ((mm - minMm) / (maxMm - minMm) * w).toFloat()
                val r = CornerRadius(barH / 2)
                // Zones
                drawRoundRect(Brand.TapeGreen, Offset(0f, top), Size(w, barH), r)
                drawRect(Brand.TapeYellow, Offset(x(115.0), top), Size(x(125.0) - x(115.0), barH))
                drawRoundRect(Brand.TapeRed, Offset(0f, top), Size(x(115.0), barH), r)
                drawRect(Brand.TapeRed, Offset(x(115.0) - barH, top), Size(barH, barH))
                // Ticks every 5 mm
                var mm = minMm
                while (mm <= maxMm + 1e-6) {
                    val tx = x(mm)
                    drawLine(Color.White.copy(alpha = 0.9f), Offset(tx, top + barH * 0.15f), Offset(tx, top + barH * (if ((mm.toInt() % 10) == 5) 0.85f else 0.5f)), strokeWidth = 3f)
                    mm += 5.0
                }
                // Uncertainty band
                val s = sigmaMm.coerceAtMost(15.0)
                drawRoundRect(Color.Black.copy(alpha = 0.18f), Offset(x((valueMm - s).coerceAtLeast(minMm)), top - 6.dp.toPx()),
                    Size(x((valueMm + s).coerceAtMost(maxMm)) - x((valueMm - s).coerceAtLeast(minMm)), barH + 12.dp.toPx()), CornerRadius(8.dp.toPx()))
                // Pointer
                val px = pos * w
                val tri = Path().apply {
                    moveTo(px, top - 2.dp.toPx())
                    lineTo(px - 14.dp.toPx(), top - 26.dp.toPx())
                    lineTo(px + 14.dp.toPx(), top - 26.dp.toPx())
                    close()
                }
                drawPath(tri, Brand.Ink)
                drawLine(Brand.Ink, Offset(px, top - 2.dp.toPx()), Offset(px, top + barH + 8.dp.toPx()), strokeWidth = 5.dp.toPx())
                drawCircle(Color.White, 6.dp.toPx(), Offset(px, top + barH / 2))
                drawCircle(Brand.Ink, 6.dp.toPx(), Offset(px, top + barH / 2), style = Stroke(3.dp.toPx()))
            }
            Row(Modifier.fillMaxWidth().padding(top = 80.dp)) {
                val labels = listOf(minMm.toInt(), 115, 125, maxMm.toInt())
                Box(Modifier.fillMaxWidth()) {
                    labels.forEach { v ->
                        val f = ((v - minMm) / (maxMm - minMm)).toFloat()
                        Text(
                            "$v", style = MaterialTheme.typography.labelMedium, color = Brand.InkSoft,
                            modifier = Modifier.align(
                                when (v) {
                                    minMm.toInt() -> Alignment.CenterStart
                                    maxMm.toInt() -> Alignment.CenterEnd
                                    else -> androidx.compose.ui.BiasAlignment(f * 2 - 1, 0f)
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** Subtle outlined container used for inline notices. */
@Composable
fun Notice(text: String, color: Color, pict: Int? = null) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(color.copy(alpha = 0.10f))
            .border(1.5.dp, color.copy(alpha = 0.55f), MaterialTheme.shapes.medium).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (pict != null) Icon(painterResource(pict), contentDescription = null, tint = color, modifier = Modifier.size(32.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Brand.Ink, fontWeight = FontWeight.SemiBold)
    }
}

/** Clickable whole-row checkbox look (consent). */
@Composable
fun CheckCard(checked: Boolean, text: String, onChange: (Boolean) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (checked) Brand.GreenSoft else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, if (checked) Brand.Green else Brand.Line),
    ) {
        Row(
            Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onChange).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(if (checked) Brand.Green else Color.White)
                    .border(2.dp, if (checked) Brand.Green else Brand.InkSoft, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) { if (checked) Text("✓", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black) }
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Brand.Ink)
        }
    }
}

/** "Listen" button: replays the spoken message (§2.7: agents who do not read). ≥ 56 dp. */
@Composable
fun ListenButton(label: String, container: Color, content: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier.heightIn(min = 56.dp), shape = RoundedCornerShape(50), color = container) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(painterResource(R.drawable.ic_volume), contentDescription = null, tint = content, modifier = Modifier.size(26.dp))
            Text(label, color = content, style = MaterialTheme.typography.titleSmall)
        }
    }
}
