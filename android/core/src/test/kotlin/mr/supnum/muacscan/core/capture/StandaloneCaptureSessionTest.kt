package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.card.StandaloneAruco
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.MeasurementResult
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.RejectionReason
import mr.supnum.muacscan.core.pipeline.StandaloneMeasurement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Standalone ArUco live capture on SIMULATED scenes (exact projections, no camera). These tests check the logic of the
 * capture (what is accepted, refused and shown); they are not a physical validation.
 */
class StandaloneCaptureSessionTest {
    /** Scene in card coordinates (mm): card at the origin, z out of the card; a vertical arm 20 mm in front of it. */
    object Scene {
        val k = StandaloneAruco.Calibration(1000.0, 1000.0, 640.0, 480.0, doubleArrayOf(0.05, -0.02, 0.0, 0.0005, -0.0003),
            StandaloneAruco.CalibrationSource.FACTORY)
        const val W = 1280
        const val H = 960
        val shoulder = doubleArrayOf(90.0, 80.0, 20.0)
        val elbow = doubleArrayOf(90.0, -90.0, 20.0)
        const val RADIUS = 25.0

        /** Camera on a circle of radius [dist] around the arm axis, at [deg] from the card normal. */
        fun camera(deg: Double, dist: Double = 420.0): Pair<DoubleArray, DoubleArray> {
            val a = Math.toRadians(deg)
            val c = doubleArrayOf(90.0 + dist * sin(a), -5.0, 20.0 + dist * cos(a))
            val target = doubleArrayOf(50.0, -5.0, 10.0)
            val f = unit(sub(target, c))
            val x = unit(cross(f, doubleArrayOf(0.0, 1.0, 0.0)))
            val y = cross(f, x)
            return doubleArrayOf(x[0], x[1], x[2], y[0], y[1], y[2], f[0], f[1], f[2]) to c
        }

        fun project(p: DoubleArray, cam: Pair<DoubleArray, DoubleArray>): Point2 {
            val (r, c) = cam
            val d = sub(p, c)
            val pc = DoubleArray(3) { i -> (0..2).sumOf { r[3 * i + it] * d[it] } }
            return StandaloneAruco.project(pc, k)
        }

        fun corners(cam: Pair<DoubleArray, DoubleArray>, shift: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0)) =
            StandaloneAruco.markerObjectPoints(50.0).map { project(add(it, shift), cam) }

        /** Silhouette edges of the cylinder at mid-arm, seen from camera centre c. */
        fun edges(cam: Pair<DoubleArray, DoubleArray>): Pair<Point2, Point2> {
            val c = cam.second
            val mid = doubleArrayOf(90.0, -5.0, 20.0)
            val dx = c[0] - mid[0]; val dz = c[2] - mid[2]
            val d = sqrt(dx * dx + dz * dz)
            val base = atan2(dz, dx)
            val off = acos(RADIUS / d)
            val pts = listOf(base + off, base - off).map { doubleArrayOf(mid[0] + RADIUS * cos(it), mid[1], mid[2] + RADIUS * sin(it)) }
            return project(pts[0], cam) to project(pts[1], cam)
        }

        fun frame(deg: Double, t: Long, cardShift: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0), calibration: StandaloneAruco.Calibration? = k,
                  brightness: Double? = 120.0, blur: Double? = 300.0, sleeve: Double? = 0.0, corners: Boolean = true,
                  shoulderOffsetPx: Double = 0.0, elbowVisibility: Double = 0.95, dist: Double = 420.0): StandaloneFrame {
            val cam = camera(deg, dist)
            val s = project(shoulder, cam)
            return StandaloneFrame(t, W, H, calibration, if (corners) corners(cam, cardShift) else null,
                Landmark(Point2(s.x, s.y + shoulderOffsetPx), 0.95), Landmark(project(elbow, cam), elbowVisibility), brightness, blur, sleeve)
        }

        private fun sub(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] - b[it] }
        private fun add(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] + b[it] }
        private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        private fun unit(a: DoubleArray): DoubleArray { val n = sqrt(a.sumOf { it * it }); return DoubleArray(3) { a[it] / n } }
    }

    private fun session(cfg: MeasurementConfig = MeasurementConfig.DEFAULT) = StandaloneCaptureSession<Double>(cfg)

    /** Sweeps the phone from -25° to +25° around the arm, 5° steps. */
    private fun sweep(s: StandaloneCaptureSession<Double>, from: Double = -25.0, to: Double = 25.0, step: Double = 5.0): StandaloneLive {
        var last = StandaloneLive()
        var deg = from
        var t = 0L
        while (deg <= to + 1e-9) {
            last = s.onFrame(Scene.frame(deg, t)) { deg }
            deg += step; t += 200
        }
        return last
    }

    @Test
    fun fullSweepEndsWithRealCountsAndMeasures() {
        val s = session()
        val live = sweep(s)
        assertTrue(live.done, "capture done: $live")
        assertEquals(StandaloneInstruction.DONE, live.instruction)
        // Ends at the 10th view (-25° … +20°): target views and target coverage are both reached.
        assertEquals(10, live.validViews)
        assertTrue(live.coverageDeg!! in 40.0..50.0, "coverage ${live.coverageDeg}")
        assertTrue(live.cameraToCardMm!! in 300.0..500.0, "distance ${live.cameraToCardMm}")
        // End to end: the kept views + silhouette edges → the perimeter of the simulated 25 mm cylinder.
        val views = s.views.map { v ->
            val (l, r) = Scene.edges(Scene.camera(v.payload))
            StandaloneAruco.View(v.corners, l, r, v.shoulder.point, v.elbow.point)
        }
        val res = StandaloneMeasurement.run(views, s.sessionCalibration!!)
        res as MeasurementResult.Success
        assertEquals(2 * PI * Scene.RADIUS, res.rawPerimeterMm, 0.5)
        assertEquals(MeasurementMode.STANDALONE_ARUCO, res.mode)
        assertTrue(res.uncertaintyMm >= MeasurementConfig.DEFAULT.uncertainty.standaloneFloorMm)
    }

    @Test
    fun coverageIsUnknownBeforeTwoViews() {
        val s = session()
        val live = s.onFrame(Scene.frame(0.0, 0)) { 0.0 }
        assertEquals(1, live.validViews)
        assertNull(live.coverageDeg, "one view: no arm axis, no coverage shown")
        assertEquals(StandaloneInstruction.TURN_AROUND, live.instruction)
    }

    @Test
    fun missingMarkerKeepsNothing() {
        val s = session()
        val live = s.onFrame(Scene.frame(0.0, 0, corners = false)) { 0.0 }
        assertEquals(StandaloneInstruction.SHOW_CARD, live.instruction)
        assertFalse(live.markerFound)
        assertTrue(StandaloneCheck.MARKER in live.failed)
        assertEquals(0, live.validViews)
        assertNull(live.cameraToCardMm)
    }

    @Test
    fun cardMovedDuringCaptureIsRefusedThenFails() {
        val s = session()
        var t = 0L
        for (deg in listOf(-25.0, -20.0, -15.0, -10.0)) s.onFrame(Scene.frame(deg, t)) { deg }.also { t += 200 }
        assertEquals(4, s.views.size)
        // The card slides 30 mm along the arm: in card coordinates the arm has moved.
        var live = StandaloneLive()
        for ((n, deg) in listOf(-5.0, 0.0, 5.0, 10.0, 15.0).withIndex()) {
            live = s.onFrame(Scene.frame(deg, t, cardShift = doubleArrayOf(0.0, 30.0, 0.0))) { deg }
            t += 200
            if (n < 4) {
                assertEquals(StandaloneInstruction.KEEP_ARM_STILL, live.instruction)
                assertTrue(live.motionMm!! > MeasurementConfig.DEFAULT.standalone.maxLiveAxisResidualMm)
            }
        }
        assertEquals(4, s.views.size, "no moved view kept")
        assertEquals(StandaloneFailure.ARM_OR_CARD_MOVED, live.failure)
    }

    /**
     * The shoulder jumps 60 px along the arm on one frame (child moving). A jump ACROSS the arm, in the direction the
     * phone moves, is partly absorbed by depth with only a few close views: a known limit (ARUCO_STANDALONE_REPORT.md).
     */
    @Test
    fun subjectMotionRefusesTheView() {
        val s = session()
        s.onFrame(Scene.frame(-10.0, 0)) { -10.0 }
        s.onFrame(Scene.frame(-5.0, 200)) { -5.0 }
        val live = s.onFrame(Scene.frame(0.0, 400, shoulderOffsetPx = 60.0)) { 0.0 }
        assertEquals(StandaloneInstruction.KEEP_ARM_STILL, live.instruction)
        assertEquals(2, s.views.size)
    }

    @Test
    fun clothedArmIsRefused() {
        val live = session().onFrame(Scene.frame(0.0, 0, sleeve = 0.6)) { 0.0 }
        assertEquals(StandaloneInstruction.UNCOVER_ARM, live.instruction)
        assertEquals(0, live.validViews)
        val unknown = session().onFrame(Scene.frame(0.0, 0, sleeve = null)) { 0.0 }
        assertEquals(StandaloneInstruction.UNCOVER_ARM, unknown.instruction, "sleeve not measured is not assumed fine")
    }

    @Test
    fun partlyVisibleArmIsRefused() {
        val hidden = session().onFrame(Scene.frame(0.0, 0, elbowVisibility = 0.1)) { 0.0 }
        assertEquals(StandaloneInstruction.SHOW_ARM, hidden.instruction)
        // Phone too close: the elbow leaves the image.
        val close = session().onFrame(Scene.frame(0.0, 0, dist = 150.0)) { 0.0 }
        assertTrue(close.instruction == StandaloneInstruction.MOVE_BACK || close.instruction == StandaloneInstruction.CARD_UNRELIABLE,
            "got ${close.instruction}")
        assertEquals(0, close.validViews)
    }

    @Test
    fun poorLightAndBlurAreRefused() {
        assertEquals(StandaloneInstruction.MORE_LIGHT, session().onFrame(Scene.frame(0.0, 0, brightness = 20.0)) { 0.0 }.instruction)
        assertEquals(StandaloneInstruction.GO_TO_SHADE, session().onFrame(Scene.frame(0.0, 0, brightness = 250.0)) { 0.0 }.instruction)
        assertEquals(StandaloneInstruction.MORE_LIGHT, session().onFrame(Scene.frame(0.0, 0, brightness = null)) { 0.0 }.instruction)
        assertEquals(StandaloneInstruction.HOLD_STILL, session().onFrame(Scene.frame(0.0, 0, blur = 10.0)) { 0.0 }.instruction)
    }

    @Test
    fun markerTooSmallAsksToComeCloser() {
        val live = session().onFrame(Scene.frame(0.0, 0, dist = 1100.0)) { 0.0 }
        assertEquals(StandaloneInstruction.MOVE_CLOSER, live.instruction)
        assertTrue(live.markerSidePx!! < 69.0)
    }

    @Test
    fun sameAngleIsNotCountedTwice() {
        val s = session()
        repeat(10) { s.onFrame(Scene.frame(0.0, it * 200L)) { 0.0 } }
        assertEquals(1, s.views.size)
    }

    @Test
    fun insufficientCoverageFailsWhenNoMoreViewsAllowed() {
        val cfg = MeasurementConfig(standalone = MeasurementConfig.Standalone(maxViews = 3))
        val s = session(cfg)
        var live = StandaloneLive()
        for ((i, deg) in listOf(0.0, 5.0, 10.0, 15.0).withIndex()) live = s.onFrame(Scene.frame(deg, i * 200L)) { deg }
        assertEquals(StandaloneFailure.COVERAGE_TOO_SMALL, live.failure)
        assertTrue(live.coverageDeg!! < 30.0)
    }

    @Test
    fun calibrationUnavailableOrChangedFails() {
        assertEquals(StandaloneFailure.CALIBRATION_UNAVAILABLE, session().onFrame(Scene.frame(0.0, 0, calibration = null)) { 0.0 }.failure)
        val unknown = StandaloneAruco.Calibration(1000.0, 1000.0, 640.0, 480.0, null, StandaloneAruco.CalibrationSource.UNKNOWN)
        assertEquals(StandaloneFailure.CALIBRATION_UNAVAILABLE, session().onFrame(Scene.frame(0.0, 0, calibration = unknown)) { 0.0 }.failure)
        val s = session()
        s.onFrame(Scene.frame(0.0, 0)) { 0.0 }
        val k = Scene.k
        val zoomed = StandaloneAruco.Calibration(k.fx * 1.02, k.fy * 1.02, k.cx, k.cy, k.distortion, k.source)
        assertEquals(StandaloneFailure.CALIBRATION_CHANGED, s.onFrame(Scene.frame(5.0, 200, calibration = zoomed)) { 5.0 }.failure)
    }

    @Test
    fun interruptionDropsViewsAndRestartStartsAgain() {
        val s = session()
        s.onFrame(Scene.frame(0.0, 0)) { 0.0 }
        s.onFrame(Scene.frame(5.0, 200)) { 5.0 }
        val live = s.interrupt()
        assertEquals(StandaloneFailure.INTERRUPTED, live.failure)
        assertEquals(0, s.views.size)
        // Frames after the interruption change nothing until the agent restarts.
        assertEquals(StandaloneFailure.INTERRUPTED, s.onFrame(Scene.frame(10.0, 400)) { 10.0 }.failure)
        s.reset()
        assertEquals(1, s.onFrame(Scene.frame(10.0, 600)) { 10.0 }.validViews)
    }

    @Test
    fun timeoutFails() {
        val s = session()
        s.onFrame(Scene.frame(0.0, 0, corners = false)) { 0.0 }
        val live = s.onFrame(Scene.frame(0.0, MeasurementConfig.DEFAULT.standalone.timeoutMs + 1, corners = false)) { 0.0 }
        assertEquals(StandaloneFailure.TIMEOUT, live.failure)
    }

    @Test
    fun rejectionsBecomeRefusalsWithoutNumbers() {
        val res = StandaloneMeasurement.run(emptyList(), Scene.k)
        res as MeasurementResult.Rejected
        assertEquals(RejectionReason.NOT_ENOUGH_KEYFRAMES, res.reason)
        val unknown = StandaloneAruco.Calibration(1000.0, 1000.0, 640.0, 480.0, null, StandaloneAruco.CalibrationSource.UNKNOWN)
        assertEquals(RejectionReason.CALIBRATION_UNAVAILABLE, (StandaloneMeasurement.run(emptyList(), unknown) as MeasurementResult.Rejected).reason)
        StandaloneAruco.Rejection.entries.forEach { StandaloneMeasurement.reason(it) } // every reason is mapped
    }
}
