package mr.supnum.muacscan.ui.flow

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mr.supnum.muacscan.R
import mr.supnum.muacscan.core.classification.NutritionClass
import mr.supnum.muacscan.core.classification.ResultColor
import mr.supnum.muacscan.core.data.CsvExporter
import mr.supnum.muacscan.data.MeasurementEntity
import mr.supnum.muacscan.ui.common.BigButton
import mr.supnum.muacscan.ui.common.colorOf
import mr.supnum.muacscan.ui.common.container
import mr.supnum.muacscan.ui.common.onColorOf
import mr.supnum.muacscan.ui.common.shareFile
import mr.supnum.muacscan.ui.design.HeroHeader
import mr.supnum.muacscan.ui.design.Notice
import mr.supnum.muacscan.ui.theme.Brand
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** E8 — history: counters per colour (also the filter), measurement cards, CSV export (T5.5). */
@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val c = container()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by c.measurements.observe().collectAsState(initial = emptyList())
    var filter by remember { mutableStateOf<ResultColor?>(null) }
    val shown = all.filter { filter == null || it.color == filter!!.name }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val exportTitle = stringResource(R.string.history_export)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        HeroHeader(
            title = stringResource(R.string.history_title, all.size),
            subtitle = stringResource(R.string.home_history_sub),
            onBack = onBack, backLabel = stringResource(R.string.back),
        ) {
            // Counters by WHO colour; tapping one filters the list.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp)) {
                Counter(stringResource(R.string.history_all), all.size, Color.White, Brand.Green, filter == null) { filter = null }
                ResultColor.entries.forEach { col ->
                    Counter(null, all.count { it.color == col.name }, colorOf(col), onColorOf(col), filter == col) { filter = if (filter == col) null else col }
                }
            }
        }
        if (all.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Notice(stringResource(R.string.history_empty), Brand.Green, R.drawable.pict_arm_uncovered)
            }
        } else {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(shown, key = { it.id }) { m -> HistoryCard(m, fmt) }
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            BigButton(exportTitle, {
                scope.launch {
                    val file = withContext(Dispatchers.IO) {
                        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                        File(dir, "mesures_muac.csv").apply { writeText(CsvExporter.toCsv(c.measurements.all())) }
                    }
                    shareFile(context, file, "text/csv", exportTitle)
                }
            }, enabled = all.isNotEmpty())
        }
    }
}

@Composable
private fun Counter(label: String?, count: Int, bg: Color, fg: Color, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = bg,
        border = if (selected) BorderStroke(3.dp, Color.White) else null,
        modifier = Modifier.size(width = if (label != null) 96.dp else 64.dp, height = 56.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("$count", color = fg, fontSize = 22.sp, fontWeight = FontWeight.Black)
            if (label != null) Text(label, color = fg, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun HistoryCard(m: MeasurementEntity, fmt: DateFormat) {
    val color = ResultColor.valueOf(m.color)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, Brand.Line),
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(78.dp).clip(RoundedCornerShape(18.dp)).background(colorOf(color)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(String.format(Locale.ROOT, "%.0f", m.correctedMuacMm), color = onColorOf(color), fontSize = 28.sp, fontWeight = FontWeight.Black)
                    Text("mm", color = onColorOf(color), style = MaterialTheme.typography.labelMedium)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(fmt.format(Date(m.timestampMs)), style = MaterialTheme.typography.titleSmall)
                when (m.nutritionClass) {
                    NutritionClass.INCOMPLETE.name -> Text(stringResource(R.string.result_incomplete))
                    NutritionClass.OUT_OF_RANGE.name -> Text(stringResource(R.string.result_out_of_range))
                }
                Text(stringResource(R.string.history_row, "", m.ageMonths, if (m.sex == "F") "♀" else "♂").removePrefix(" · "), style = MaterialTheme.typography.bodyMedium, color = Brand.InkSoft)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (m.needsTapeCheck) Text("📏", fontSize = 20.sp)
                    if (m.oedema == "YES") Text("🦶", fontSize = 20.sp)
                    if (m.syncedAtMs != null) Text(stringResource(R.string.history_synced), style = MaterialTheme.typography.labelMedium, color = Brand.GreenDark)
                }
                m.tapeMuacMm?.let { Text(stringResource(R.string.history_tape, it), style = MaterialTheme.typography.bodyMedium, color = Brand.GreenDark) }
            }
            Box(Modifier.size(14.dp).clip(CircleShape).background(colorOf(color)))
        }
    }
}
