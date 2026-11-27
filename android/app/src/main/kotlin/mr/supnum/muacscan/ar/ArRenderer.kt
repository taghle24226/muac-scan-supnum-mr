package mr.supnum.muacscan.ar

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.Log
import com.google.ar.core.Frame
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.NotYetAvailableException
import com.google.ar.core.exceptions.SessionPausedException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.DepthSampler
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.objecttest.ObjectTestCalculator
import mr.supnum.muacscan.core.objecttest.ObjectTestResult
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Live information published once per frame for the Compose overlay. */
data class LiveArInfo(
    val tracking: Boolean = false,
    val trackingFailure: TrackingFailureReason? = null,
    /** Median raw depth (mm) in a window around the screen centre, or null. */
    val centerDistanceMm: Double? = null,
    val centerReliablePixels: Int = 0,
    val depthWidth: Int = 0,
    val depthHeight: Int = 0,
    val focalPx: Double? = null,
)

sealed interface ObjectTestOutcome {
    data class Ok(val result: ObjectTestResult) : ObjectTestOutcome
    /** No confident depth around the tapped object. */
    data object NoDepth : ObjectTestOutcome
    data object NotTracking : ObjectTestOutcome
}

/**
 * GL renderer for the ARCore preview (T1.2) with the phase 1 measurements:
 * distance at the screen centre and the "test objet" computation (T1.3).
 */
class ArRenderer(
    private val controller: ArSessionController,
    private val displayRotation: () -> Int,
    private val config: MeasurementConfig = MeasurementConfig.DEFAULT,
    /** Phase 1 tools (centre distance, object test). Off for the capture screen. */
    private val phase1Tools: Boolean = true,
) : GLSurfaceView.Renderer {

    /** Called on the GL thread after the background is drawn, with the view size in pixels. */
    @Volatile
    var frameListener: ((Frame, Int, Int) -> Unit)? = null
    private val background = BackgroundRenderer()
    private val sampler = DepthSampler(config.depth, config.geometry.edgeThreshold)
    private val objectCalculator = ObjectTestCalculator(config)
    private var viewWidth = 0
    private var viewHeight = 0
    private var geometryDirty = true
    private var textureBound = false

    private val _live = MutableStateFlow(LiveArInfo())
    val live: StateFlow<LiveArInfo> = _live

    private val _objectTest = MutableStateFlow<ObjectTestOutcome?>(null)
    val objectTest: StateFlow<ObjectTestOutcome?> = _objectTest

    /** Two edge taps in view coordinates, consumed on the next frame. */
    @Volatile
    private var pendingEdges: Pair<Point2, Point2>? = null

    fun requestObjectTest(edgeA: Point2, edgeB: Point2) {
        pendingEdges = edgeA to edgeB
    }

    fun clearObjectTest() {
        _objectTest.value = null
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        background.createOnGlThread()
        textureBound = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewWidth = width
        viewHeight = height
        geometryDirty = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val session = controller.session ?: return
        if (!textureBound) {
            session.setCameraTextureName(background.textureId)
            textureBound = true
        }
        if (geometryDirty) {
            session.setDisplayGeometry(displayRotation(), viewWidth, viewHeight)
            geometryDirty = false
        }
        val frame = try {
            session.update()
        } catch (e: SessionPausedException) {
            return
        } catch (e: Exception) {
            Log.w("MuacScan", "session.update failed", e)
            return
        }
        background.draw(frame)
        frameListener?.invoke(frame, viewWidth, viewHeight)
        if (!phase1Tools) return

        val camera = frame.camera
        val tracking = camera.trackingState == TrackingState.TRACKING
        val edges = pendingEdges
        if (!tracking) {
            _live.value = LiveArInfo(tracking = false, trackingFailure = camera.trackingFailureReason)
            if (edges != null) {
                pendingEdges = null
                _objectTest.value = ObjectTestOutcome.NotTracking
            }
            return
        }
        val intrinsics = ArFrameData.intrinsics(camera)
        val depth = try {
            frame.acquireRawDepthImage16Bits().use { d ->
                frame.acquireRawDepthConfidenceImage().use { c ->
                    val dense = ArFrameData.denseDepthImage(frame)
                    try { ArFrameData.depthMap(d, c, dense) } finally { dense?.close() }
                }
            }
        } catch (e: NotYetAvailableException) {
            null
        } catch (e: IllegalStateException) {
            null // depth disabled on this phone
        }

        val center = ArFrameData.viewToImage(frame, listOf(Point2(viewWidth / 2.0, viewHeight / 2.0)))[0]
        val centerSample = depth?.let {
            sampler.sampleAround(it, intrinsics.width, intrinsics.height, center, config.depth.centerWindowHalfPx)
        }
        _live.value = LiveArInfo(
            tracking = true,
            centerDistanceMm = centerSample?.medianMm,
            centerReliablePixels = centerSample?.reliablePixels ?: 0,
            depthWidth = depth?.width ?: 0,
            depthHeight = depth?.height ?: 0,
            focalPx = intrinsics.fx,
        )

        if (edges != null) {
            pendingEdges = null
            val img = ArFrameData.viewToImage(frame, listOf(edges.first, edges.second))
            val r = depth?.let { objectCalculator.compute(img[0], img[1], it, intrinsics) }
            _objectTest.value = if (r == null) ObjectTestOutcome.NoDepth else ObjectTestOutcome.Ok(r)
            if (r != null) {
                Log.i("MuacScan", "object test: w=%.1fpx Z=%.0fmm f=%.0fpx d=%.1fmm P=%.1fmm n=%d".format(
                    r.widthPx, r.zSurfaceMm, r.focalPx, r.diameterMm, r.perimeterMm, r.reliableDepthPixels))
            }
        }
    }
}
