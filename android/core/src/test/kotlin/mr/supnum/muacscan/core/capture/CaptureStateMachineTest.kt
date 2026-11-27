package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.quality.GuidanceMessage
import mr.supnum.muacscan.core.quality.QualityCheck
import mr.supnum.muacscan.core.quality.QualityReport
import mr.supnum.muacscan.core.util.Angles
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CaptureStateMachineTest {
    private val cfg = MeasurementConfig.Capture()
    private val green = QualityReport(GuidanceMessage.PERFECT, emptySet())
    private val notTracking = QualityReport(GuidanceMessage.NOT_TRACKING, setOf(QualityCheck.TRACKING))
    private val noArm = QualityReport(GuidanceMessage.SHOW_LEFT_ARM, setOf(QualityCheck.ARM_VISIBLE))
    private val tooFar = QualityReport(GuidanceMessage.MOVE_CLOSER, setOf(QualityCheck.DISTANCE))
    private val blurry = QualityReport(GuidanceMessage.HOLD_STILL, setOf(QualityCheck.BLUR))

    private fun deg(d: Double) = Angles.toRad(d)

    /** Drives the machine to Capturing at t = 1000 ms. */
    private fun startCapture(sm: CaptureStateMachine<Int>): Long {
        sm.onFrame(notTracking, 0, null) { 0 }
        sm.onFrame(green, 500, deg(0.0)) { 0 }
        assertInstanceOf(CaptureState.Ready::class.java, sm.state)
        sm.onFrame(green, 999, deg(0.0)) { 0 }
        assertInstanceOf(CaptureState.Ready::class.java, sm.state)
        sm.onFrame(green, 1000, deg(0.0)) { 0 }
        assertInstanceOf(CaptureState.Capturing::class.java, sm.state)
        return 1000
    }

    @Test
    fun `pre-capture transitions`() {
        val sm = CaptureStateMachine<Int>(cfg)
        assertEquals(CaptureState.NotTracking, sm.state)
        assertEquals(CaptureState.NotTracking, sm.onFrame(notTracking, 0, null) { 0 })
        assertEquals(CaptureState.Searching(GuidanceMessage.SHOW_LEFT_ARM), sm.onFrame(noArm, 10, null) { 0 })
        assertEquals(CaptureState.Adjusting(GuidanceMessage.MOVE_CLOSER, setOf(QualityCheck.DISTANCE)), sm.onFrame(tooFar, 20, null) { 0 })
        assertEquals(CaptureState.Ready(30), sm.onFrame(green, 30, 0.0) { 0 })
        // One bad frame is tolerated (greenGraceFrames = 1): the hold goes on…
        assertEquals(CaptureState.Ready(30, misses = 1), sm.onFrame(blurry, 300, 0.0) { 0 })
        // …a second one resets the green timer.
        sm.onFrame(blurry, 350, 0.0) { 0 }
        assertInstanceOf(CaptureState.Adjusting::class.java, sm.state)
        assertEquals(CaptureState.Ready(400), sm.onFrame(green, 400, 0.0) { 0 })
        assertInstanceOf(CaptureState.Ready::class.java, sm.onFrame(green, 899, 0.0) { 0 })
        assertInstanceOf(CaptureState.Capturing::class.java, sm.onFrame(green, 900, 0.0) { 0 })
        // Capture never starts on a non-green frame, even after the hold time.
        val sm2 = CaptureStateMachine<Int>(cfg)
        sm2.onFrame(green, 0, 0.0) { 0 }
        assertInstanceOf(CaptureState.Ready::class.java, sm2.onFrame(blurry, 600, 0.0) { 0 })
        assertInstanceOf(CaptureState.Capturing::class.java, sm2.onFrame(green, 700, 0.0) { 0 })
    }

    @Test
    fun `capture completes early once coverage and count are reached`() {
        val sm = CaptureStateMachine<Int>(cfg)
        var t = startCapture(sm)
        var payloads = 0
        // Sweep 8° per frame: after 8 frames coverage is 56°, after 9 frames 64°.
        for (i in 1..20) {
            t += 100
            val s = sm.onFrame(green, t, deg(8.0 * i)) { payloads++; i }
            if (s == CaptureState.Processing) break
        }
        assertEquals(CaptureState.Processing, sm.state)
        assertEquals(9, sm.keyframes.size)
        assertEquals(8, payloads, "payload is only built for kept frames")
        assertEquals(CaptureState.Done, sm.onProcessingFinished(true))
    }

    @Test
    fun `frames too close in angle are not kept`() {
        val sel = KeyFrameSelector<Int>(cfg)
        assertTrue(sel.offer(deg(0.0), 0))
        assertFalse(sel.offer(deg(4.9), 1))
        assertTrue(sel.offer(deg(5.1), 2))
        assertFalse(sel.offer(deg(-4.0), 3))
        assertEquals(2, sel.count)
    }

    @Test
    fun `selector caps at 12 keyframes`() {
        val sel = KeyFrameSelector<Int>(cfg)
        for (i in 0 until 20) sel.offer(deg(2.0 * i), i)
        assertTrue(sel.count <= 12)
        val sel2 = KeyFrameSelector<Int>(cfg.copy(targetCoverageDeg = 200.0))
        for (i in 0 until 20) sel2.offer(deg(6.0 * i), i)
        assertEquals(12, sel2.count)
        assertTrue(sel2.isFull)
        assertFalse(sel2.offer(deg(170.0), 99))
    }

    @Test
    fun `timeout with acceptable set goes to processing`() {
        val sm = CaptureStateMachine<Int>(cfg)
        var t = startCapture(sm)
        // 8 frames covering 42° (6° steps): acceptable (≥ 30°) but not complete (< 60°).
        for (i in 1..7) { t += 100; sm.onFrame(green, t, deg(6.0 * i)) { i } }
        assertInstanceOf(CaptureState.Capturing::class.java, sm.state)
        sm.onFrame(blurry, 4000, deg(50.0)) { 99 }
        assertEquals(CaptureState.Processing, sm.state)
    }

    @Test
    fun `timeout without enough frames fails`() {
        val sm = CaptureStateMachine<Int>(cfg)
        startCapture(sm)
        sm.onFrame(blurry, 2000, deg(10.0)) { 1 }
        assertEquals(CaptureState.Failed(CaptureFailure.CAPTURE_INCOMPLETE), sm.onFrame(blurry, 4000, deg(20.0)) { 1 })
        // Frames after a terminal state are ignored.
        assertEquals(CaptureState.Failed(CaptureFailure.CAPTURE_INCOMPLETE), sm.onFrame(green, 4100, deg(20.0)) { 1 })
    }

    @Test
    fun `losing tracking during capture fails`() {
        val sm = CaptureStateMachine<Int>(cfg)
        startCapture(sm)
        assertEquals(CaptureState.Failed(CaptureFailure.TRACKING_LOST), sm.onFrame(notTracking, 1100, null) { 0 })
    }

    @Test
    fun `progress is reported`() {
        val sm = CaptureStateMachine<Int>(cfg)
        startCapture(sm)
        val s = sm.onFrame(green, 1100, deg(30.0)) { 1 } as CaptureState.Capturing
        assertEquals(2, s.keyframes)
        assertEquals(30.0, s.coverageDeg, 1e-9)
        assertEquals(minOf(2.0 / 8, 30.0 / 60), s.progress, 1e-9)
    }

    @Test
    fun `search timeout`() {
        val sm = CaptureStateMachine<Int>(cfg)
        sm.onFrame(noArm, 0, null) { 0 }
        assertEquals(CaptureState.Failed(CaptureFailure.SEARCH_TIMEOUT), sm.onFrame(noArm, cfg.searchTimeoutMs, null) { 0 })
    }

    @Test
    fun `processing failure and reset`() {
        val sm = CaptureStateMachine<Int>(cfg)
        var t = startCapture(sm)
        for (i in 1..20) { t += 100; if (sm.onFrame(green, t, deg(8.0 * i)) { i } == CaptureState.Processing) break }
        assertEquals(CaptureState.Failed(CaptureFailure.PROCESSING_FAILED), sm.onProcessingFinished(false))
        sm.reset()
        assertEquals(CaptureState.NotTracking, sm.state)
        assertTrue(sm.keyframes.isEmpty())
        // onProcessingFinished outside Processing is a no-op.
        assertEquals(CaptureState.NotTracking, sm.onProcessingFinished(true))
    }
}
