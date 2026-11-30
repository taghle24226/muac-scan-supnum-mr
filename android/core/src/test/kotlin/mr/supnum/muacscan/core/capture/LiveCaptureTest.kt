package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.DepthMap
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.Point3
import mr.supnum.muacscan.core.model.Pose
import mr.supnum.muacscan.core.model.Quaternion
import mr.supnum.muacscan.core.quality.GuidanceMessage
import mr.supnum.muacscan.core.quality.QualityChecker
import mr.supnum.muacscan.core.util.Angles
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin

class LiveCaptureTest {
    private val cfg = MeasurementConfig()
    private val intr = Intrinsics(1000.0, 1000.0, 320.0, 240.0, 640, 480)
    private val identity = Pose(Point3.ZERO, Quaternion.IDENTITY)

    /** Depth 160×120 (ratio 4): `depthAt(y)` gives the depth for image row y. */
    private fun depth(depthAt: (Double) -> Int) = DepthMap(160, 120, IntArray(160 * 120) { i -> depthAt((i / 160 + 0.5) * 4) }, IntArray(160 * 120) { 255 })

    /** Vertical stripes (sharp) with mean ≈ 128. */
    private val sharpLuma = FloatArray(640 * 480) { i -> if ((i % 640) % 4 < 2) 78f else 178f }

    private fun obs(
        shoulder: Point2? = Point2(320.0, 140.0), elbow: Point2? = Point2(320.0, 340.0),
        d: DepthMap? = depth { 600 }, card: Double? = null, pose: Pose = identity, tracking: Boolean = true,
    ) = FrameObservation(tracking, pose, intr, shoulder?.let { Landmark(it, 0.9) }, elbow?.let { Landmark(it, 0.9) }, d, card, sharpLuma, 0.0)

    @Test
    fun `arcore frame facing the arm is all green`() {
        val e = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(obs())
        assertEquals(600.0, e.zSurfaceMm!!, 1e-9)
        assertEquals(1000.0 / 600, e.pxPerMm!!, 1e-9)
        assertEquals(0.0, e.input.obliquityDeg!!, 1e-6)
        assertEquals(Point3(0.0, 60.0, -600.0), e.armStartWorld)
        assertTrue(e.input.blurVariance!! > cfg.quality.minBlurVariance)
        assertEquals(128.0, e.input.brightness!!, 0.5)
        val report = QualityChecker(cfg).evaluate(e.input, MeasurementMode.ARCORE)
        assertEquals(GuidanceMessage.PERFECT, report.message)
    }

    @Test
    fun `tilted arm gives the expected obliquity`() {
        // Shoulder at 600 mm, elbow at 700 mm: axis leans 100 mm in depth.
        val e = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(obs(d = depth { y -> if (y < 240) 600 else 700 }))
        val s = e.armStartWorld!!; val el = e.armEndWorld!!
        val expected = Angles.toDeg(atan(kotlin.math.abs(el.z - s.z) / kotlin.math.abs(el.y - s.y)))
        assertEquals(expected, e.input.obliquityDeg!!, 1e-6)
        assertTrue(e.input.obliquityDeg!! > 20)
    }

    @Test
    fun `distance and missing depth`() {
        val far = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(obs(d = depth { 800 }))
        assertEquals(GuidanceMessage.MOVE_CLOSER, QualityChecker(cfg).evaluate(far.input, MeasurementMode.ARCORE).message)
        val none = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(obs(d = null))
        assertNull(none.input.distanceMm)
        assertNull(none.armStartWorld)
        assertEquals(GuidanceMessage.NO_DEPTH, QualityChecker(cfg).evaluate(none.input, MeasurementMode.ARCORE).message)
    }

    @Test
    fun `no person or arm too short`() {
        val e = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(obs(shoulder = null))
        assertFalse(e.input.armDetected)
        assertNotNull(e.input.brightness)
        assertEquals(GuidanceMessage.SHOW_LEFT_ARM, QualityChecker(cfg).evaluate(e.input, MeasurementMode.ARCORE).message)
        val short = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(obs(elbow = Point2(320.0, 160.0)))
        assertFalse(short.input.armDetected)
    }

    @Test
    fun `card mode uses the marker scale`() {
        val e = LiveFrameEvaluator(cfg, MeasurementMode.CARD).evaluate(obs(d = null, card = 0.5))
        assertEquals(500.0, e.zSurfaceMm!!, 1e-9)
        assertEquals(2.0, e.pxPerMm!!, 1e-9)
        assertNull(e.input.distanceMm)
        assertTrue(e.input.markerDetected)
        assertEquals(GuidanceMessage.PERFECT, QualityChecker(cfg).evaluate(e.input, MeasurementMode.CARD).message)
        val noCard = LiveFrameEvaluator(cfg, MeasurementMode.CARD).evaluate(obs(d = null, card = null))
        assertEquals(GuidanceMessage.SHOW_CARD, QualityChecker(cfg).evaluate(noCard.input, MeasurementMode.CARD).message)
    }

    /** Camera orbiting the arm (vertical, at (0, 0, −600)) by β degrees, always facing it. */
    private fun orbit(betaDeg: Double): Pose {
        val b = Angles.toRad(betaDeg)
        val mid = Point3(0.0, 0.0, -600.0)
        return Pose(mid + Point3(600 * sin(b), 0.0, 600 * cos(b)), Quaternion.fromAxisAngle(Point3(0.0, 1.0, 0.0), b))
    }

    @Test
    fun `capture session freezes the axis and sweeps keyframes`() {
        val evaluator = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE)
        val checker = QualityChecker(cfg)
        val session = CaptureSession<Int>(cfg.capture)
        var t = 0L
        var frozen: Any? = null
        var beta = 0.0
        while (t < 5000 && session.state !is CaptureState.Processing) {
            // Same image for every pose: the evaluator only uses the pose for unprojection/obliquity.
            val pose = orbit(beta)
            val e = evaluator.evaluate(obs(pose = pose))
            val st = session.onFrame(e, checker.evaluate(e.input, MeasurementMode.ARCORE), pose, t) { t.toInt() }
            if (st is CaptureState.Capturing) {
                if (frozen == null) frozen = session.estimator else assertSame(frozen, session.estimator)
                beta += 7.0
            }
            t += 100
        }
        assertInstanceOf(CaptureState.Processing::class.java, session.state)
        assertTrue(session.machine.keyframes.size >= cfg.capture.minKeyframes)
        session.reset()
        assertNull(session.estimator)
    }

    @Test
    fun `announcer rate limits and avoids repeats`() {
        val a = GuidanceAnnouncer(cfg.guidance)
        assertEquals(GuidanceMessage.MOVE_CLOSER, a.offer(GuidanceMessage.MOVE_CLOSER, 0))
        assertNull(a.offer(GuidanceMessage.HOLD_STILL, 1999))
        assertEquals(GuidanceMessage.HOLD_STILL, a.offer(GuidanceMessage.HOLD_STILL, 2000))
        assertNull(a.offer(GuidanceMessage.HOLD_STILL, 5000))
        assertEquals(GuidanceMessage.HOLD_STILL, a.offer(GuidanceMessage.HOLD_STILL, 8000))
        a.reset()
        assertEquals(GuidanceMessage.HOLD_STILL, a.offer(GuidanceMessage.HOLD_STILL, 8001))
    }

    @Test
    fun `phone held still - smoothed depth gives the distance and diagnostics`() {
        val sparse = DepthMap(160, 120, IntArray(160 * 120) { 0 }, IntArray(160 * 120) { 0 }, IntArray(160 * 120) { 600 })
        val e = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(obs(d = sparse))
        assertEquals(600.0, e.zSurfaceMm!!, 1e-9)
        assertTrue(e.diag.depthReliablePixels!! >= cfg.depth.minReliablePixels)
        assertEquals(GuidanceMessage.PERFECT, QualityChecker(cfg).evaluate(e.input, MeasurementMode.ARCORE).message)
        // Without the smoothed depth the same frame would block on NO_DEPTH.
        val rawOnly = DepthMap(160, 120, IntArray(160 * 120) { 0 }, IntArray(160 * 120) { 0 })
        val blocked = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(obs(d = rawOnly))
        assertEquals(GuidanceMessage.NO_DEPTH, QualityChecker(cfg).evaluate(blocked.input, MeasurementMode.ARCORE).message)
        assertEquals(0, blocked.diag.depthReliablePixels)
    }

    @Test
    fun `arm diagnostics name the rejection reason`() {
        val noPerson = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(obs(shoulder = null, elbow = null))
        assertEquals(ArmIssue.NO_PERSON, noPerson.diag.armIssue)
        val short = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(obs(elbow = Point2(320.0, 160.0)))
        assertEquals(ArmIssue.TOO_SHORT, short.diag.armIssue)
        val low = FrameObservation(true, identity, intr, Landmark(Point2(320.0, 140.0), 0.2), Landmark(Point2(320.0, 340.0), 0.9), depth { 600 }, null, sharpLuma, 0.0)
        val lowE = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(low)
        assertEquals(ArmIssue.SHOULDER_HIDDEN, lowE.diag.armIssue)
        assertEquals(0.2, lowE.diag.shoulderVisibility!!, 1e-9)
        assertEquals(null, LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(obs()).diag.armIssue)
    }

    @Test
    fun `precise message when the left arm is not usable`() {
        val checker = QualityChecker(cfg)
        fun msg(ls: Double, le: Double, rs: Double? = null, re: Double? = null, elbow: Point2 = Point2(320.0, 340.0)): Pair<ArmIssue?, GuidanceMessage> {
            val o = FrameObservation(true, identity, intr, Landmark(Point2(320.0, 140.0), ls), Landmark(elbow, le), depth { 600 }, null, sharpLuma, 0.0,
                rs?.let { Landmark(Point2(200.0, 140.0), it) }, re?.let { Landmark(Point2(200.0, 340.0), it) })
            val e = LiveFrameEvaluator(cfg, MeasurementMode.ARCORE).evaluate(o)
            return e.diag.armIssue to checker.evaluate(e.input, MeasurementMode.ARCORE).message
        }
        // Field case (2026-11-30): shoulder 0.99, elbow 0.13, right arm not clearly visible.
        assertEquals(ArmIssue.ELBOW_HIDDEN to GuidanceMessage.SHOW_ELBOW, msg(0.99, 0.13))
        assertEquals(ArmIssue.SHOULDER_HIDDEN to GuidanceMessage.SHOW_SHOULDER, msg(0.1, 0.9))
        // Child facing the camera, right arm clearly visible: tell the agent to turn the child.
        assertEquals(ArmIssue.WRONG_ARM to GuidanceMessage.WRONG_ARM, msg(0.99, 0.13, rs = 0.95, re = 0.9))
        assertEquals(ArmIssue.LOW_VISIBILITY to GuidanceMessage.SHOW_LEFT_ARM, msg(0.2, 0.2))
        // Arm too small in the image: too far.
        assertEquals(ArmIssue.TOO_SHORT to GuidanceMessage.MOVE_CLOSER, msg(0.9, 0.9, elbow = Point2(320.0, 160.0)))
        assertEquals(null to GuidanceMessage.PERFECT, msg(0.9, 0.9))
    }
}
