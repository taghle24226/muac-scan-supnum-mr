package mr.supnum.muacscan.ui.phase1

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mr.supnum.muacscan.R
import mr.supnum.muacscan.ar.ArRenderer
import mr.supnum.muacscan.ar.ArSessionController
import mr.supnum.muacscan.ar.ArStatus
import mr.supnum.muacscan.ar.LiveArInfo
import mr.supnum.muacscan.ar.ObjectTestOutcome
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.data.ObjectTestLog
import java.util.Locale

private val Overlay = Color(0xCC000000)
private val Good = Color(0xFF2E7D32)
private val Warn = Color(0xFFF9A825)
private val Bad = Color(0xFFC62828)

/** Shared AR scaffolding: controller + renderer bound to this screen's lifetime. */
@Composable
private fun rememberAr(): Pair<ArSessionController, ArRenderer> {
    val activity = LocalActivity.current ?: error("AR screens need an Activity")
    return remember {
        val controller = ArSessionController(MeasurementConfig.DEFAULT.capture.minCpuImageWidthPx)
        controller to ArRenderer(controller, { displayRotation(activity) })
    }
}

@Composable
private fun StatusBanner(status: ArStatus, live: LiveArInfo) {
    val text = when (status) {
        ArStatus.Idle -> stringResource(R.string.ar_starting)
        ArStatus.Installing -> stringResource(R.string.ar_installing)
        ArStatus.Unsupported -> stringResource(R.string.ar_unsupported)
        is ArStatus.Error -> stringResource(R.string.ar_error, status.detail)
        is ArStatus.Running -> when {
            !status.depthSupported -> stringResource(R.string.ar_no_depth_api)
            !live.tracking -> stringResource(R.string.guidance_not_tracking)
            else -> null
        }
    } ?: return
    Text(
        text,
        color = Color.White,
        fontSize = 20.sp,
        modifier = Modifier.fillMaxWidth().background(Bad).padding(16.dp),
    )
}

private fun Double.fmt(decimals: Int = 1) = String.format(Locale.ROOT, "%.${decimals}f", this)

/** T1.2: camera preview + median raw depth at the screen centre. */
@Composable
fun DistanceScreen(onBack: () -> Unit) {
    val (controller, renderer) = rememberAr()
    val status by controller.status.collectAsState()
    val live by renderer.live.collectAsState()
    val q = MeasurementConfig.DEFAULT.quality
    Box(Modifier.fillMaxSize()) {
        ArCameraView(controller, renderer, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height / 2)
            drawCircle(Color.White, radius = 24f, center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(4f))
            drawCircle(Color.White, radius = 4f, center = c)
        }
        Column(Modifier.fillMaxWidth().safeDrawingPadding()) {
            StatusBanner(status, live)
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Overlay).safeDrawingPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val d = live.centerDistanceMm
            val color = when {
                d == null -> Bad
                d < q.minDistanceMm || d > q.maxDistanceMm -> Warn
                else -> Good
            }
            Text(
                if (d == null) stringResource(R.string.distance_unknown) else stringResource(R.string.distance_value, d.fmt(0)),
                color = color, fontSize = 40.sp,
            )
            Text(
                stringResource(R.string.distance_details, live.centerReliablePixels, live.depthWidth, live.depthHeight, live.focalPx?.fmt(0) ?: "—"),
                color = Color.White, fontSize = 18.sp,
            )
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.back), fontSize = 18.sp, color = Color.White)
            }
        }
    }
}

/** T1.3: tap the two edges of a tube → diameter and perimeter, logged to CSV for 05_evaluation. */
@Composable
fun ObjectTestScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val (controller, renderer) = rememberAr()
    val status by controller.status.collectAsState()
    val live by renderer.live.collectAsState()
    val outcome by renderer.objectTest.collectAsState()
    val taps = remember { mutableStateListOf<Offset>() }
    val log = remember { ObjectTestLog(context.applicationContext) }
    var savedCount by remember { mutableIntStateOf(log.count()) }
    var objectId by remember { mutableStateOf("") }
    var refMm by remember { mutableStateOf("") }
    var light by remember { mutableStateOf(ObjectTestLog.Light.SHADE) }
    var distanceCm by remember { mutableStateOf("") }

    Box(Modifier.fillMaxSize()) {
        ArCameraView(controller, renderer, Modifier.fillMaxSize())
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures { p ->
                    if (taps.size >= 2) {
                        taps.clear()
                        renderer.clearObjectTest()
                    }
                    taps += p
                    if (taps.size == 2) {
                        renderer.requestObjectTest(Point2(taps[0].x.toDouble(), taps[0].y.toDouble()), Point2(taps[1].x.toDouble(), taps[1].y.toDouble()))
                    }
                }
            },
        ) {
            taps.forEach { drawCircle(Color.Yellow, radius = 14f, center = it) }
            if (taps.size == 2) drawLine(Color.Yellow, taps[0], taps[1], strokeWidth = 4f)
        }
        Column(Modifier.fillMaxWidth().safeDrawingPadding()) {
            StatusBanner(status, live)
            Text(
                stringResource(if (taps.size < 2) R.string.object_test_hint else R.string.object_test_hint_again),
                color = Color.White, fontSize = 18.sp,
                modifier = Modifier.fillMaxWidth().background(Overlay).padding(12.dp),
            )
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Overlay).safeDrawingPadding().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (val o = outcome) {
                null -> Text(
                    live.centerDistanceMm?.let { stringResource(R.string.distance_value, it.fmt(0)) } ?: stringResource(R.string.distance_unknown),
                    color = Color.White, fontSize = 18.sp,
                )
                ObjectTestOutcome.NoDepth -> Text(stringResource(R.string.object_test_no_depth), color = Bad, fontSize = 18.sp)
                ObjectTestOutcome.NotTracking -> Text(stringResource(R.string.guidance_not_tracking), color = Bad, fontSize = 18.sp)
                is ObjectTestOutcome.Ok -> {
                    val r = o.result
                    Text(stringResource(R.string.object_test_perimeter, r.perimeterMm.fmt()), color = if (r.depthReliable) Good else Warn, fontSize = 32.sp)
                    Text(
                        stringResource(R.string.object_test_details, r.diameterMm.fmt(), r.perimeterPinholeMm.fmt(), r.widthPx.fmt(), r.zSurfaceMm.fmt(0), r.focalPx.fmt(0), r.reliableDepthPixels),
                        color = Color.White, fontSize = 18.sp,
                    )
                    if (!r.depthReliable) Text(stringResource(R.string.object_test_depth_weak), color = Warn, fontSize = 18.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    objectId, { objectId = it }, label = { Text(stringResource(R.string.object_id)) },
                    singleLine = true, modifier = Modifier.weight(1f), textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                )
                OutlinedTextField(
                    refMm, { refMm = it }, label = { Text(stringResource(R.string.object_ref_mm)) },
                    singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                )
                OutlinedTextField(
                    distanceCm, { distanceCm = it }, label = { Text(stringResource(R.string.object_distance_cm)) },
                    singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ObjectTestLog.Light.entries.forEach { l ->
                    FilterChip(
                        selected = light == l, onClick = { light = l },
                        label = { Text(stringResource(l.label), fontSize = 18.sp) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val ok = (outcome as? ObjectTestOutcome.Ok)?.result
                Button(
                    onClick = {
                        if (ok != null) {
                            log.append(ok, objectId, refMm.replace(',', '.').toDoubleOrNull(), distanceCm.toIntOrNull(), light)
                            savedCount = log.count()
                            taps.clear()
                            renderer.clearObjectTest()
                        }
                    },
                    enabled = ok != null && objectId.isNotBlank(),
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.object_save), fontSize = 18.sp) }
                OutlinedButton(
                    onClick = { log.share(context) },
                    enabled = savedCount > 0,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.object_share, savedCount), fontSize = 18.sp, color = Color.White) }
            }
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.back), fontSize = 18.sp, color = Color.White)
            }
        }
    }
}
