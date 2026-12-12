package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Point2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DepthSamplerTest {
    private val sampler = DepthSampler(MeasurementConfig.Depth(), 0.5)

    @Test
    fun `off centre strip inside centred crop samples the arm and excludes the background`() {
        // Four depth columns cover image x=[25,75), with centres at 31.25,43.75,56.25,68.75.
        val depth = DepthMap(4, 2, intArrayOf(600, 900, 900, 900, 600, 900, 900, 900), IntArray(8) { 255 },
            uvOriginX = -0.5, uvScaleX = 2.0)
        val arm = sampler.sampleAround(depth, 100, 2, Point2(31.25, 1.0), 1.0)!!
        assertEquals(600.0, arm.medianMm)
        assertEquals(2, arm.reliablePixels)
        assertNull(sampler.sampleAround(depth, 100, 2, Point2(12.5, 1.0), 1.0))
    }

    @Test
    fun `invalid scale and out of image depth samples are excluded`() {
        fun map(scale: Double) = DepthMap(4, 1, intArrayOf(900, 600, 600, 900), IntArray(4) { 255 },
            uvOriginX = 0.25, uvScaleX = scale)
        assertNull(sampler.sampleRegion(map(0.0), 100, 10) { _, _ -> true })
        assertEquals(2, sampler.sampleRegion(map(0.5), 100, 10) { _, _ -> true }!!.reliablePixels)
    }
}
