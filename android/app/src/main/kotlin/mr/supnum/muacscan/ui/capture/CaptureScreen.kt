package mr.supnum.muacscan.ui.capture

import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import mr.supnum.muacscan.core.quality.QualityCheck
import mr.supnum.muacscan.core.capture.ArmIssue
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mr.supnum.muacscan.R
import mr.supnum.muacscan.ar.ArRenderer
import mr.supnum.muacscan.ar.ArSessionController
import mr.supnum.muacscan.ar.ArStatus
import mr.supnum.muacscan.audio.GuidanceAudio
import mr.supnum.muacscan.capture.ArmOverlay
import mr.supnum.muacscan.capture.CaptureController
import mr.supnum.muacscan.capture.CapturedFrame
import mr.supnum.muacscan.capture.CaptureUi
import mr.supnum.muacscan.capture.Haptics
import mr.supnum.muacscan.core.capture.CaptureState
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.ui.phase1.ArCameraView
import mr.supnum.muacscan.ui.phase1.displayRotation

private val Red = Color(0xFFD32F2F)
private val Orange = Color(0xFFF57C00)
private val Green = Color(0xFF2E7D32)
private val Panel = Color(0xE6000000)

/**
 * E4 — guided capture (T4.2): ARCore preview, arm overlay (S, E, M), coloured frame, one message
 * at a time with pictogram and audio, circular progress, failure with "Recommencer" (T4.7).
 * ARCore mode when the Depth API is available, card mode otherwise (§2.5).
 */
@Composable
fun CaptureScreen(
    onBack: () -> Unit,
    forceCardMode: Boolean = false,
    /** Measurement flow: called once with the keyframes; null = stand-alone phase 4 screen. */
    onCaptured: ((List<CapturedFrame>, MeasurementMode) -> Unit)? = null,
) {
    val activity = LocalActivity.current ?: error("needs an Activity")
    val context = LocalContext.current
    val config = MeasurementConfig.DEFAULT
    val arController = remember { ArSessionController(config.capture.minCpuImageWidthPx) }
    val renderer = remember { ArRenderer(arController, { displayRotation(activity) }, config, phase1Tools = false) }
    val status by arController.status.collectAsState()

    Box(Modifier.fillMaxSize()) {
        ArCameraView(arController, renderer, Modifier.fillMaxSize())
        when (val s = status) {
            is ArStatus.Running -> {
                val mode = if (s.depthSupported && !forceCardMode) MeasurementMode.ARCORE else MeasurementMode.CARD
                val settings = mr.supnum.muacscan.ui.common.container().settings
                val audio = remember { GuidanceAudio(context) { settings.state.value.audioLanguage } }
                val controller = remember(mode) {
                    CaptureController(
                        context.applicationContext, mode, config,
                        displayRotation = { displayRotation(activity) },
                        cameraId = { arController.session?.cameraConfig?.cameraId },
                        speak = { m -> audio.play(m) },
                        haptics = Haptics(context.applicationContext, config.guidance.hapticPulseMs),
                    )
                }
                DisposableEffect(controller) {
                    renderer.frameListener = controller::onGlFrame
                    onDispose {
                        renderer.frameListener = null
                        controller.close()
                        audio.close()
                    }
                }
                val ui by controller.ui.collectAsState()
                if (onCaptured != null && ui.state is CaptureState.Processing && ui.captured.isNotEmpty()) {
                    androidx.compose.runtime.LaunchedEffect(ui.captured) { onCaptured(ui.captured, mode) }
                }
                CaptureOverlay(ui, onRestart = controller::restart, onBack = onBack)
            }
            else -> StatusPanel(s, onBack)
        }
    }
}

@Composable
private fun StatusPanel(status: ArStatus, onBack: () -> Unit) {
    val text = when (status) {
        ArStatus.Idle -> stringResource(R.string.ar_starting)
        ArStatus.Installing -> stringResource(R.string.ar_installing)
        ArStatus.Unsupported -> stringResource(R.string.ar_unsupported)
        is ArStatus.Error -> stringResource(R.string.ar_error, status.detail)
        is ArStatus.Running -> ""
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.Bottom) {
        Text(text, color = Color.White, fontSize = 20.sp, modifier = Modifier.fillMaxWidth().background(Panel).padding(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.back), fontSize = 18.sp, color = Color.White)
        }
    }
}

private fun frameColor(state: CaptureState): Color = when (state) {
    CaptureState.NotTracking, is CaptureState.Searching, is CaptureState.Failed -> Red
    is CaptureState.Adjusting -> Orange
    is CaptureState.Ready, is CaptureState.Capturing, CaptureState.Processing, CaptureState.Done -> Green
}

@Composable
private fun CaptureOverlay(ui: CaptureUi, onRestart: () -> Unit, onBack: () -> Unit) {
    val color = frameColor(ui.state)
    Box(Modifier.fillMaxSize().border(10.dp, color)) {
        ui.overlay?.let { ArmLines(it, color) }
        Column(Modifier.fillMaxWidth().safeDrawingPadding().padding(12.dp)) {
            if (ui.mode == MeasurementMode.CARD) {
                Text(stringResource(R.string.capture_card_mode), color = Color.White, fontSize = 18.sp,
                    modifier = Modifier.fillMaxWidth().background(Panel).padding(8.dp))
            }
            Row(
                Modifier.fillMaxWidth().background(color.copy(alpha = 0.9f), RoundedCornerShape(12.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(painterResource(GuidanceTexts.pictogram(ui.message)), contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
                Text(stringResource(GuidanceTexts.text(ui.message)), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
        }
        when (val s = ui.state) {
            is CaptureState.Capturing -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(progress = { s.progress.toFloat() }, modifier = Modifier.size(120.dp), color = Green, strokeWidth = 10.dp)
                Text(pluralStringResource(R.plurals.capture_progress, s.keyframes, s.keyframes, s.coverageDeg.toInt()), color = Color.White, fontSize = 18.sp,
                    modifier = Modifier.background(Panel).padding(8.dp))
            }
            CaptureState.Processing, CaptureState.Done -> BottomCard(
                pluralStringResource(R.plurals.capture_done, ui.captured.size, ui.captured.size), Green,
                primary = stringResource(R.string.restart) to onRestart, onBack = onBack,
            )
            is CaptureState.Failed -> BottomCard(
                stringResource(GuidanceTexts.failure(s.reason)), Red,
                primary = stringResource(R.string.restart) to onRestart, onBack = onBack,
            )
            else -> Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(12.dp)) {
                if (mr.supnum.muacscan.BuildConfig.DEBUG) {
                    DiagnosticPanel(ui)
                } else {
                    Text(
                        stringResource(R.string.capture_debug, ui.distanceMm?.toInt()?.toString() ?: "—", ui.analysisFps.toInt()),
                        color = Color.White, fontSize = 18.sp, modifier = Modifier.background(Panel).padding(8.dp),
                    )
                }
                OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.back), fontSize = 18.sp, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun ArmLines(o: ArmOverlay, color: Color) {
    Canvas(Modifier.fillMaxSize()) {
        fun off(p: mr.supnum.muacscan.core.model.Point2) = Offset(p.x.toFloat(), p.y.toFloat())
        val s = off(o.shoulder); val e = off(o.elbow); val m = off(o.mid)
        drawLine(color, s, e, strokeWidth = 6f)
        // Short perpendicular tick at M: where the MUAC is measured.
        val dx = e.x - s.x; val dy = e.y - s.y
        val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
        val n = Offset(-dy / len, dx / len) * (len * 0.2f)
        drawLine(Color.White, m - n, m + n, strokeWidth = 6f)
        drawCircle(Color(0xFFFF9800), 16f, s)
        drawCircle(Color(0xFFE040FB), 16f, e)
        drawCircle(Color.White, 12f, m)
        drawCircle(Color.Black, 12f, m, style = Stroke(3f))
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.BottomCard(text: String, color: Color, primary: Pair<String, () -> Unit>, onBack: () -> Unit) {
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(12.dp)
            .background(Panel, RoundedCornerShape(12.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text, color = color, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Button(onClick = primary.second, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(primary.first, fontSize = 20.sp) }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.back), fontSize = 18.sp, color = Color.White)
        }
    }
}

/**
 * Field diagnostic (test builds only): every live check with its measured value and threshold, so
 * that a tester can tell exactly why the capture does not start. Tap to fold/unfold.
 */
@Composable
internal fun DiagnosticPanel(ui: CaptureUi) {
    val q = MeasurementConfig().quality
    val lm = MeasurementConfig().landmarks
    val depthMin = MeasurementConfig().depth.minReliablePixels
    var open by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(true) }
    val i = ui.input
    val d = ui.diag
    fun f2(v: Double?) = v?.let { String.format(java.util.Locale.ROOT, "%.2f", it) } ?: "—"
    fun n(v: Number?) = v?.toInt()?.toString() ?: "—"
    val failed = ui.failed
    val rows = buildList {
        if (ui.visionError) add(false to stringResource(R.string.diag_models_error))
        add((QualityCheck.TRACKING !in failed) to stringResource(R.string.diag_tracking))
        add((QualityCheck.BRIGHTNESS !in failed) to stringResource(R.string.diag_light, n(i?.brightness), n(q.minBrightness), n(q.maxBrightness)))
        val armOk = QualityCheck.ARM_VISIBLE !in failed
        add(armOk to when (d?.armIssue) {
            ArmIssue.NO_PERSON, null -> if (armOk) stringResource(R.string.diag_arm_ok, f2(d?.shoulderVisibility), f2(d?.elbowVisibility)) else stringResource(R.string.diag_no_person)
            ArmIssue.LOW_VISIBILITY -> stringResource(R.string.diag_low_visibility, f2(d.shoulderVisibility), f2(d.elbowVisibility), f2(lm.minVisibility))
            ArmIssue.TOO_SHORT -> stringResource(R.string.diag_too_short, n(d.armLengthPx), n(d.minArmLengthPx))
        })
        if (armOk) {
            add((QualityCheck.SLEEVE !in failed) to stringResource(R.string.diag_sleeve, i?.sleeveFraction?.let { n(it * 100) } ?: "—", n(q.maxSleeveFraction * 100)))
            if (ui.mode == MeasurementMode.ARCORE) {
                add((QualityCheck.DISTANCE !in failed) to stringResource(R.string.diag_distance, n(i?.distanceMm), n(q.minDistanceMm), n(q.maxDistanceMm), n(d?.depthReliablePixels), depthMin))
            } else {
                add((QualityCheck.CARD !in failed) to stringResource(R.string.diag_card))
            }
            add((QualityCheck.ANGLE !in failed) to stringResource(R.string.diag_angle, n(i?.obliquityDeg), n(q.maxObliquityDeg)))
        }
        add((QualityCheck.BLUR !in failed) to stringResource(R.string.diag_blur, n(i?.blurVariance), n(q.minBlurVariance)))
    }
    Column(
        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).clickable { open = !open }.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(stringResource(R.string.diag_title, ui.analysisFps.toInt()), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (open) rows.forEach { (ok, text) ->
            Text((if (ok) "✓ " else "✗ ") + text, color = if (ok) Color(0xFF8BE28F) else Color(0xFFFF8A80), fontSize = 15.sp)
        }
    }
}
