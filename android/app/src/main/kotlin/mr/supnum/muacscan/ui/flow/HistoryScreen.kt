package mr.supnum.muacscan.ui.flow

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mr.supnum.muacscan.R
import mr.supnum.muacscan.core.classification.ResultColor
import mr.supnum.muacscan.core.data.CsvExporter
import mr.supnum.muacscan.ui.common.BigButton
import mr.supnum.muacscan.ui.common.BigOutlinedButton
import mr.supnum.muacscan.ui.common.colorOf
import mr.supnum.muacscan.ui.common.container
import mr.supnum.muacscan.ui.common.shareFile
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** E8 — history (date, age, MUAC, colour), colour filter, CSV export (T5.5). */
@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val c = container()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by c.measurements.observe().collectAsState(initial = emptyList())
    var filter by remember { mutableStateOf<ResultColor?>(null) }
    val shown = all.filter { filter == null || it.color == filter!!.name }
    val exportTitle = stringResource(R.string.history_export)
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("📋 " + stringResource(R.string.history_title, all.size), fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(filter == null, { filter = null }, label = { Text(stringResource(R.string.history_all), fontSize = 18.sp) })
            ResultColor.entries.forEach { col ->
                FilterChip(filter == col, { filter = col }, label = { Box(Modifier.size(22.dp).background(colorOf(col), CircleShape)) })
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it.id }) { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(28.dp).background(colorOf(ResultColor.valueOf(m.color)), CircleShape))
                    Column(Modifier.weight(1f)) {
                        Text(String.format(Locale.ROOT, "%.0f mm", m.correctedMuacMm) + (if (m.needsTapeCheck) "  📏" else ""), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.history_row, fmt.format(Date(m.timestampMs)), m.ageMonths, m.sex), fontSize = 18.sp)
                        m.tapeMuacMm?.let { Text(stringResource(R.string.history_tape, it), fontSize = 18.sp) }
                        if (m.syncedAtMs != null) Text(stringResource(R.string.history_synced), fontSize = 18.sp)
                    }
                }
                HorizontalDivider()
            }
        }
        BigButton(stringResource(R.string.history_export), {
            scope.launch {
                val file = withContext(Dispatchers.IO) {
                    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                    File(dir, "mesures_muac.csv").apply { writeText(CsvExporter.toCsv(c.measurements.all())) }
                }
                shareFile(context, file, "text/csv", exportTitle)
            }
        }, enabled = all.isNotEmpty())
        BigOutlinedButton(stringResource(R.string.back), onBack)
    }
}
