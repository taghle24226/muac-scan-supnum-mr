package mr.supnum.muacscan.measure

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.MeasurementResult
import mr.supnum.muacscan.core.model.RejectionReason
import mr.supnum.muacscan.vision.FrameSegmenter
import org.junit.Assert.assertEquals
import org.junit.Test

class MeasurementOrchestratorTest {
    @Test fun inferenceFailureRetainsFrameSlots() = runBlocking {
        val frames = SimulatedCapture.frames(SimulatedCapture.Case.MAM)
        val service = MeasurementOrchestrator({ FrameSegmenter { _, _ -> error("decoder unavailable") } })
        val outcome = service.measure(frames, MeasurementMode.ARCORE)
        assertEquals(RejectionReason.INFERENCE_FAILED, (outcome.result as MeasurementResult.Rejected).reason)
        assertEquals(frames.size, outcome.diagnostics.size)
    }

    @Test fun modelLoadFailureIsRecoverable() = runBlocking {
        val service = MeasurementOrchestrator({ error("model unavailable") })
        val outcome = service.measure(emptyList(), MeasurementMode.ARCORE)
        assertEquals(RejectionReason.INFERENCE_FAILED, (outcome.result as MeasurementResult.Rejected).reason)
    }

    @Test(expected = CancellationException::class)
    fun cancellationEscapes() {
        runBlocking { MeasurementOrchestrator({ throw CancellationException() }).measure(emptyList(), MeasurementMode.ARCORE) }
    }
}
