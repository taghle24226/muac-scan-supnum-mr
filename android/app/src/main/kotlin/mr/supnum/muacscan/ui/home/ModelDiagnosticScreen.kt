package mr.supnum.muacscan.ui.home

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Paint
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mr.supnum.muacscan.R
import mr.supnum.muacscan.ui.common.container
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.image.Image
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.models.ModelCatalog
import mr.supnum.muacscan.core.models.ModelDescriptor
import mr.supnum.muacscan.core.models.ModelRole
import mr.supnum.muacscan.core.models.ModelStatus
import mr.supnum.muacscan.core.models.Platform
import mr.supnum.muacscan.ui.common.BigButton
import mr.supnum.muacscan.ui.common.BigOutlinedButton
import mr.supnum.muacscan.ui.design.Choice
import mr.supnum.muacscan.ui.design.Notice
import mr.supnum.muacscan.ui.design.Pill
import mr.supnum.muacscan.ui.design.ScreenScaffold
import mr.supnum.muacscan.ui.design.SectionCard
import mr.supnum.muacscan.ui.theme.Brand
import mr.supnum.muacscan.vision.ModelAssets
import mr.supnum.muacscan.vision.VisionModels

/** One timing result of the diagnostic benchmark (synthetic image: speed and memory only, never accuracy). */
data class ModelTiming(val id: String, val runs: Int, val medianMs: Long?, val pssDeltaMb: Int?, val error: String? = null)

/**
 * Team diagnostic (Tools): catalogue of models with versions, licences and bundled files, and a timing
 * benchmark of the selected RUNNABLE models on a synthetic image. The selection here never changes the
 * measurement flow, which always uses [VisionModels.reference].
 */
@Composable
fun ModelDiagnosticScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val c = container()
    val scope = rememberCoroutineScope()
    val selection = remember {
        mutableStateMapOf<ModelRole, String>().apply { ModelRole.entries.forEach { put(it, VisionModels.reference.idFor(it)) } }
    }
    val results = remember { mutableStateListOf<ModelTiming>() }
    var running by remember { mutableStateOf(false) }

    ScreenScaffold(
        title = stringResource(R.string.models_title),
        onBack = onBack, backLabel = stringResource(R.string.back),
        pict = R.drawable.pict_tracking,
        bottomBar = {
            BigButton(stringResource(if (running) R.string.models_benchmark_running else R.string.models_benchmark), enabled = !running, onClick = {
                running = true
                results.clear()
                scope.launch {
                    val r = withContext(Dispatchers.Default) { benchmark(context, selection.toMap(), c.config) }
                    results.addAll(r)
                    running = false
                }
            })
            if (results.isNotEmpty()) {
                BigOutlinedButton(stringResource(R.string.models_share), onClick = { shareCsv(context, results.toList()) })
            }
        },
    ) {
        Notice(stringResource(R.string.models_explain), Brand.Saffron, R.drawable.pict_tracking)
        for (role in ModelRole.entries) {
            SectionCard(title = stringResource(roleLabel(role))) {
                for (d in ModelCatalog.forRole(role, Platform.ANDROID)) {
                    ModelRow(context, d, selected = selection[role] == d.id) { selection[role] = d.id }
                }
            }
        }
        if (results.isNotEmpty()) {
            SectionCard(title = stringResource(R.string.models_benchmark)) {
                for (t in results) {
                    val name = ModelCatalog.byId(t.id)?.displayName ?: t.id
                    Text(
                        if (t.error != null) stringResource(R.string.models_benchmark_failed, name, t.error)
                        else stringResource(R.string.models_benchmark_result, name, (t.medianMs ?: 0L).toInt(), t.runs, t.pssDeltaMb ?: 0),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                Text(stringResource(R.string.models_benchmark_note), style = MaterialTheme.typography.bodyMedium, color = Brand.InkSoft)
            }
        }
    }
}

private fun roleLabel(role: ModelRole) = when (role) {
    ModelRole.POSE -> R.string.models_role_pose
    ModelRole.ARM_SEGMENTATION -> R.string.models_role_segmentation
    ModelRole.CLOTHING -> R.string.models_role_clothing
}

@Composable
private fun ModelRow(context: Context, d: ModelDescriptor, selected: Boolean, onSelect: () -> Unit) {
    val (label, color) = when (d.status) {
        ModelStatus.REFERENCE -> R.string.models_status_reference to Brand.Green
        ModelStatus.CANDIDATE_LICENCE_PENDING -> R.string.models_status_pending to Brand.Saffron
        ModelStatus.CANDIDATE_LICENCE_BLOCKED -> R.string.models_status_blocked to Brand.TapeRed
        ModelStatus.PLANNED -> R.string.models_status_planned to Brand.InkSoft
    }
    val sizes = remember(d.id) { d.files.map { assetSizeMb(context, it) } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(d.displayName, style = MaterialTheme.typography.titleMedium)
        Pill(stringResource(label), color.copy(alpha = 0.14f), color)
        Text(stringResource(R.string.models_version, d.version), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.models_licence, d.licence), style = MaterialTheme.typography.bodyMedium)
        if (d.files.isNotEmpty()) {
            val present = sizes.all { it != null }
            Text(
                if (present) stringResource(R.string.models_file_present, "%.1f".format(sizes.sumOf { it ?: 0.0 })) else stringResource(R.string.models_file_missing),
                style = MaterialTheme.typography.bodyMedium, color = if (present) Brand.Green else Brand.InkSoft,
            )
        }
        if (d.runnable && VisionModels.unavailableReason(d) == null) {
            Choice(stringResource(R.string.models_select), selected, onClick = onSelect)
        }
    }
}

private fun assetSizeMb(context: Context, name: String): Double? = runCatching {
    context.assets.open("${ModelAssets.DIR}/$name").use { s ->
        var n = 0L
        val buf = ByteArray(1 shl 16)
        while (true) { val r = s.read(buf); if (r < 0) break; n += r }
        n / 1e6
    }
}.getOrNull()

private fun pssMb(): Int = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss / 1024

/** A plain synthetic scene (vertical "arm" on a darker background): timing only. */
private fun syntheticArgb(w: Int, h: Int): IntArray {
    val bmp = createBitmap(w, h)
    val canvas = Canvas(bmp)
    canvas.drawColor(AColor.rgb(70, 80, 90))
    canvas.drawRoundRect(w * 0.40f, h * 0.10f, w * 0.60f, h * 0.90f, 60f, 60f, Paint().apply { color = AColor.rgb(176, 120, 90) })
    return IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h); bmp.recycle() }
}

private fun <T> timeRuns(runs: Int, block: () -> T): Long {
    block() // warm-up (first inference compiles kernels / delegates)
    val ms = List(runs) { val t0 = SystemClock.elapsedRealtime(); block(); SystemClock.elapsedRealtime() - t0 }.sorted()
    return ms[ms.size / 2]
}

private fun benchmark(context: Context, selection: Map<ModelRole, String>, config: mr.supnum.muacscan.core.config.MeasurementConfig): List<ModelTiming> {
    val out = mutableListOf<ModelTiming>()
    val w = 720
    val h = 960
    val argb = syntheticArgb(w, h)
    val bitmap = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888)
    val s = Point2(w * 0.5, h * 0.15)
    val e = Point2(w * 0.5, h * 0.85)
    val len = e.distanceTo(s)
    val u = (e - s) * (1.0 / len)
    val arm = ArmFrame(s, e, s + (e - s) * 0.5, u, u.perpendicular(), len)
    fun run(id: String, runs: Int, make: () -> AutoCloseable, call: (AutoCloseable) -> Unit) {
        val before = pssMb()
        out += try {
            make().use { model -> ModelTiming(id, runs, timeRuns(runs) { call(model) }, pssMb() - before) }
        } catch (t: Throwable) {
            ModelTiming(id, 0, null, null, t.message ?: t.javaClass.simpleName)
        }
    }
    selection[ModelRole.POSE]?.let { id ->
        run(id, 5, { VisionModels.pose(context, id, config.guidance) }) { (it as mr.supnum.muacscan.vision.PoseEstimator).detect(bitmap) }
    }
    selection[ModelRole.CLOTHING]?.let { id ->
        run(id, 5, { VisionModels.clothing(context, id, config.quality) }) {
            (it as mr.supnum.muacscan.vision.ClothingDetector).clothesFraction(bitmap, arm, 2.0, 0.2 * len)
        }
    }
    selection[ModelRole.ARM_SEGMENTATION]?.let { id ->
        val image = Image(w, h, argb)
        run(id, 3, { VisionModels.armSegmenter(context, id, config) }) { (it as mr.supnum.muacscan.vision.ArmSegmenter).segment(image, arm) }
    }
    bitmap.recycle()
    return out
}

private fun shareCsv(context: Context, results: List<ModelTiming>) {
    val header = "platform,device,model,version,runs,median_ms,pss_delta_mb,error,input"
    val rows = results.map { t ->
        val d = ModelCatalog.byId(t.id)
        listOf("android", "${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})", t.id, d?.version ?: "", t.runs,
            t.medianMs ?: "", t.pssDeltaMb ?: "", t.error ?: "", "synthetic 720x960").joinToString(",") { "\"" + it.toString().replace("\"", "'") + "\"" }
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "MUAC-Scan model timing")
        putExtra(Intent.EXTRA_TEXT, (listOf(header) + rows).joinToString("\n"))
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
