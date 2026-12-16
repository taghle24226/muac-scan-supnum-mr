package mr.supnum.muacscan.ui.capture

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import mr.supnum.muacscan.R
import mr.supnum.muacscan.audio.GuidanceAudio
import mr.supnum.muacscan.capture.CameraState
import mr.supnum.muacscan.capture.Haptics
import mr.supnum.muacscan.capture.StandaloneCamera
import mr.supnum.muacscan.capture.StandaloneCameraInfo
import mr.supnum.muacscan.capture.StandaloneCapture
import mr.supnum.muacscan.capture.StandaloneCaptureController
import mr.supnum.muacscan.capture.StandaloneUi
import mr.supnum.muacscan.core.capture.CalibrationStatus
import mr.supnum.muacscan.core.capture.StandaloneCheck
import mr.supnum.muacscan.core.capture.StandaloneFailure
import mr.supnum.muacscan.core.capture.StandaloneInstruction
import mr.supnum.muacscan.core.card.StandaloneAruco
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.image.PreviewMapping
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.ui.common.calibrationReasonText
import mr.supnum.muacscan.ui.common.container
import mr.supnum.muacscan.vision.CameraImages
import java.util.Locale

private val Red = Color(0xFFD32F2F)
private val Orange = Color(0xFFF57C00)
private val Green = Color(0xFF2E7D32)
private val Panel = Color(0xE6000000)

/**
 * EXPERIMENTAL standalone ArUco capture (no ARCore): Camera2 preview, live guidance from the real analysis, then
 * [onCaptured] with the kept views. Shown only when this mode was chosen; never replaces another mode by itself.
 */
@Composable
fun StandaloneCaptureScreen(onBack: () -> Unit, onCaptured: ((StandaloneCapture) -> Unit)? = null) {
    val context = LocalContext.current
    val config = MeasurementConfig.DEFAULT
    val info = remember { StandaloneCameraInfo.probe(context.applicationContext, config.standalone) }
    if (info.status != CalibrationStatus.AVAILABLE || info.cameraId == null) {
        StandaloneUnavailable(info.status, onBack)
        return
    }
    val settings = container().settings
    val audio = remember { GuidanceAudio(context) { settings.state.value.audioLanguage } }
    val rotation = remember { CameraImages.uprightRotation(context, info.cameraId, Surface.ROTATION_0) }
    var cameraRef by remember { mutableStateOf<StandaloneCamera?>(null) }
    val controller = remember {
        StandaloneCaptureController(
            context.applicationContext, config, rotation,
            speak = { i -> audio.play("sa_" + i.name.lowercase(Locale.ROOT), instructionText(i)) },
            haptics = Haptics(context.applicationContext, config.guidance.hapticPulseMs),
            onFirstView = { cameraRef?.lockFocus() },
        )
    }
    val ui by controller.ui.collectAsState()
    var surface by remember { mutableStateOf<SurfaceTexture?>(null) }
    var resumed by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) resumed = true
            if (e == Lifecycle.Event.ON_PAUSE) resumed = false
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    // The camera runs only while the screen is visible; leaving it (call, screen off, other app) is an interruption.
    DisposableEffect(surface, resumed) {
        val st = surface
        val cam = if (st != null && resumed) {
            info.previewSize?.let { st.setDefaultBufferSize(it.width, it.height) }
            StandaloneCamera(context.applicationContext, info, config.standalone, controller::wantsFrame, controller::onFrame, controller::onCameraState)
                .also { it.open(Surface(st)) }
        } else null
        cameraRef = cam
        onDispose {
            if (cam != null) {
                cam.close()
                controller.onCameraState(CameraState.Disconnected)
            }
            cameraRef = null
        }
    }
    DisposableEffect(Unit) { onDispose { controller.close(); audio.close() } }
    val captured = ui.captured
    if (onCaptured != null && captured != null) LaunchedEffect(captured) { onCaptured(captured) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraPreview(info, rotation) { surface = it }
        StandaloneOverlay(ui, onRestart = controller::restart, onBack = onBack)
    }
}

@Composable
private fun CameraPreview(info: StandaloneCameraInfo, rotation: Int, onSurface: (SurfaceTexture?) -> Unit) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { fill(this@apply, info, rotation, w, h); onSurface(st) }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { fill(this@apply, info, rotation, w, h) }
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { onSurface(null); return true }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                }
            }
        },
    )
}

/** The preview fills the view without distortion (centred crop), exactly as [PreviewMapping] maps the overlay. */
private fun fill(view: TextureView, info: StandaloneCameraInfo, rotation: Int, w: Int, h: Int) {
    val p = info.previewSize ?: return
    val (uw, uh) = PreviewMapping.uprightSize(p.width, p.height, rotation)
    val s = PreviewMapping.fillScale(uw, uh, w, h)
    view.setTransform(Matrix().apply { setScale((uw * s / w).toFloat(), (uh * s / h).toFloat(), w / 2f, h / 2f) })
}

internal fun instructionText(i: StandaloneInstruction): Int = when (i) {
    StandaloneInstruction.SHOW_CARD -> R.string.sa_show_card
    StandaloneInstruction.CARD_UNRELIABLE -> R.string.sa_card_unreliable
    StandaloneInstruction.MOVE_CLOSER -> R.string.sa_move_closer
    StandaloneInstruction.MOVE_BACK -> R.string.sa_move_back
    StandaloneInstruction.SHOW_ARM -> R.string.sa_show_arm
    StandaloneInstruction.MORE_LIGHT -> R.string.sa_more_light
    StandaloneInstruction.GO_TO_SHADE -> R.string.sa_go_to_shade
    StandaloneInstruction.HOLD_STILL -> R.string.sa_hold_still
    StandaloneInstruction.UNCOVER_ARM -> R.string.sa_uncover_arm
    StandaloneInstruction.KEEP_ARM_STILL -> R.string.sa_keep_arm_still
    StandaloneInstruction.TURN_AROUND -> R.string.sa_turn_around
    StandaloneInstruction.DONE -> R.string.sa_done
    StandaloneInstruction.FAILED -> R.string.sa_failed
}

private fun pictogram(i: StandaloneInstruction): Int = when (i) {
    StandaloneInstruction.SHOW_CARD, StandaloneInstruction.CARD_UNRELIABLE -> R.drawable.pict_card
    StandaloneInstruction.MOVE_CLOSER, StandaloneInstruction.MOVE_BACK -> R.drawable.pict_distance
    StandaloneInstruction.SHOW_ARM -> R.drawable.pict_show_arm
    StandaloneInstruction.MORE_LIGHT -> R.drawable.pict_light
    StandaloneInstruction.GO_TO_SHADE -> R.drawable.pict_shade
    StandaloneInstruction.HOLD_STILL, StandaloneInstruction.KEEP_ARM_STILL, StandaloneInstruction.FAILED -> R.drawable.pict_hold_still
    StandaloneInstruction.UNCOVER_ARM -> R.drawable.pict_arm_uncovered
    StandaloneInstruction.TURN_AROUND -> R.drawable.pict_rotate
    StandaloneInstruction.DONE -> R.drawable.pict_ok
}

internal fun failureText(f: StandaloneFailure): Int = when (f) {
    StandaloneFailure.TIMEOUT -> R.string.sa_fail_timeout
    StandaloneFailure.ARM_OR_CARD_MOVED -> R.string.sa_fail_moved
    StandaloneFailure.CALIBRATION_CHANGED -> R.string.sa_fail_calibration_changed
    StandaloneFailure.CALIBRATION_UNAVAILABLE -> R.string.sa_fail_calibration
    StandaloneFailure.INTERRUPTED -> R.string.sa_fail_interrupted
    StandaloneFailure.COVERAGE_TOO_SMALL -> R.string.sa_fail_coverage
}

@Composable
private fun StandaloneUnavailable(status: CalibrationStatus, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom)) {
        Text(stringResource(R.string.sa_unavailable_title), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(calibrationReasonText(status)), color = Color.White, fontSize = 18.sp, modifier = Modifier.testTag("sa_unavailable_reason"))
        Text(stringResource(R.string.sa_unavailable_help), color = Color.White, fontSize = 16.sp)
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.back), fontSize = 18.sp, color = Color.White)
        }
    }
}

private fun fmt(v: Double?, digits: Int = 0) = v?.let { String.format(Locale.ROOT, "%.${digits}f", it) } ?: "—"

/** Stateless overlay (tested with given states): every value shown comes from [ui]; unknown values are "—". */
@Composable
internal fun StandaloneOverlay(ui: StandaloneUi, onRestart: () -> Unit, onBack: () -> Unit) {
    val live = ui.live
    val color = when {
        live.failure != null -> Red
        live.done -> Green
        live.instruction == StandaloneInstruction.TURN_AROUND -> Green
        live.markerFound && live.armFound -> Orange
        else -> Red
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    Box(Modifier.fillMaxSize().onSizeChanged { size = it }.border(10.dp, color)) {
        if (ui.imageWidth > 0 && size.width > 0) {
            Canvas(Modifier.fillMaxSize()) {
                fun v(p: Point2): Offset {
                    val q = PreviewMapping.sourceToView(p, ui.imageWidth, ui.imageHeight, ui.rotation, size.width, size.height)
                    return Offset(q.x.toFloat(), q.y.toFloat())
                }
                ui.marker?.let { m ->
                    val path = Path().apply { moveTo(v(m[0]).x, v(m[0]).y); m.drop(1).forEach { lineTo(v(it).x, v(it).y) }; close() }
                    drawPath(path, if (StandaloneCheck.MARKER_POSE in live.failed || StandaloneCheck.MARKER_SIZE in live.failed) Orange else Green, style = Stroke(6f))
                }
                val s = ui.shoulder; val e = ui.elbow
                if (s != null && e != null) {
                    drawLine(color, v(s), v(e), strokeWidth = 6f)
                    drawCircle(Color(0xFFFF9800), 16f, v(s))
                    drawCircle(Color(0xFFE040FB), 16f, v(e))
                    drawCircle(Color.White, 12f, v(Point2((s.x + e.x) / 2, (s.y + e.y) / 2)))
                }
            }
        }
        Column(Modifier.fillMaxWidth().safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.sa_title), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().background(Panel).padding(8.dp))
            Row(
                Modifier.fillMaxWidth().background(color.copy(alpha = 0.9f), RoundedCornerShape(12.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(painterResource(pictogram(live.instruction)), contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
                Text(stringResource(instructionText(live.instruction)), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("sa_instruction"))
            }
            if (live.validViews == 0 && live.failure == null) {
                Text(stringResource(R.string.sa_hint), color = Color.White, fontSize = 15.sp, modifier = Modifier.background(Panel).padding(8.dp))
            }
        }
        val failure = live.failure
        when {
            failure != null -> BottomCard(stringResource(failureText(failure)), Red, stringResource(R.string.restart) to onRestart, onBack)
            live.done -> BottomCard(stringResource(R.string.sa_done), Green, null, onBack)
            else -> Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LivePanel(ui)
                OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.back), fontSize = 18.sp, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun LivePanel(ui: StandaloneUi) {
    val live = ui.live
    val q = MeasurementConfig.DEFAULT.quality
    val s = MeasurementConfig.DEFAULT.standalone
    val a = StandaloneAruco.Config()
    val rows = buildList {
        when (val c = ui.camera) {
            CameraState.Opening -> add(false to stringResource(R.string.sa_camera_opening))
            is CameraState.Error -> add(false to stringResource(R.string.sa_camera_error, c.code))
            else -> Unit
        }
        if (ui.visionError) add(false to stringResource(R.string.diag_models_error))
        add(live.markerFound to stringResource(if (live.markerFound) R.string.sa_marker_found else R.string.sa_marker_missing))
        if (live.reprojectionPx != null) add((StandaloneCheck.MARKER_POSE !in live.failed) to stringResource(R.string.sa_marker_pose, fmt(live.reprojectionPx, 2), fmt(a.maxReprojectionPx, 1)))
        if (live.cameraToCardMm != null) add(true to stringResource(R.string.sa_distance, fmt(live.cameraToCardMm!! / 10)))
        if (live.motionMm != null) add((StandaloneCheck.MOTION !in live.failed) to stringResource(R.string.sa_motion, fmt(live.motionMm, 1), fmt(s.maxLiveAxisResidualMm)))
        if (live.armFound) {
            add((StandaloneCheck.BRIGHTNESS !in live.failed) to stringResource(R.string.sa_check_light, fmt(live.brightness), fmt(q.minBrightness), fmt(q.maxBrightness)))
            add((StandaloneCheck.BLUR !in live.failed) to stringResource(R.string.sa_check_blur, fmt(live.blurVariance), fmt(q.minBlurVariance)))
            add((StandaloneCheck.SLEEVE !in live.failed) to stringResource(R.string.sa_check_sleeve, fmt(live.sleeveFraction?.times(100)), fmt(q.maxSleeveFraction * 100)))
        }
    }
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.sa_views, live.validViews, live.targetViews), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("sa_views"))
        LinearProgressIndicator(progress = { (live.validViews.toFloat() / live.targetViews.coerceAtLeast(1)).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = Green)
        val cov = live.coverageDeg
        if (cov == null) {
            Text(stringResource(R.string.sa_coverage_unknown), color = Color.White, fontSize = 16.sp, modifier = Modifier.testTag("sa_coverage"))
        } else {
            Text(stringResource(R.string.sa_coverage, fmt(cov), fmt(live.targetCoverageDeg)), color = Color.White, fontSize = 16.sp, modifier = Modifier.testTag("sa_coverage"))
            LinearProgressIndicator(progress = { (cov / live.targetCoverageDeg).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = Green)
        }
        rows.forEach { (ok, text) -> Text((if (ok) "✓ " else "✗ ") + text, color = if (ok) Color(0xFF8BE28F) else Color(0xFFFF8A80), fontSize = 15.sp) }
        if (ui.analysisFps > 0) Text(stringResource(R.string.sa_fps, fmt(ui.analysisFps, 1)), color = Color.White, fontSize = 13.sp)
    }
}

@Composable
private fun BoxScope.BottomCard(text: String, color: Color, primary: Pair<String, () -> Unit>?, onBack: () -> Unit) {
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(12.dp)
            .background(Panel, RoundedCornerShape(12.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text, color = color, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("sa_final"))
        primary?.let { Button(onClick = it.second, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(it.first, fontSize = 20.sp) } }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.back), fontSize = 18.sp, color = Color.White)
        }
    }
}
