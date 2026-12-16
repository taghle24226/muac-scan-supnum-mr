package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.card.CameraCalibration
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.MeasurementMode
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CaptureModesTest {
    private fun opt(c: DeviceCapabilities, m: MeasurementMode) = CaptureModes.options(c).first { it.mode == m }

    @Test
    fun phoneWithoutArCoreOffersOnlyStandaloneWhenCalibrated() {
        val c = DeviceCapabilities(arSupported = false, arDepth = null, calibration = CalibrationStatus.AVAILABLE, segmentation = true)
        assertEquals(listOf(ModeUnavailable.AR_NOT_SUPPORTED), opt(c, MeasurementMode.ARCORE).reasons)
        assertEquals(listOf(ModeUnavailable.AR_NOT_SUPPORTED), opt(c, MeasurementMode.CARD).reasons)
        assertTrue(opt(c, MeasurementMode.STANDALONE_ARUCO).available)
        val options = CaptureModes.options(c)
        assertNull(CaptureModes.resolve(ModeChoice.AUTO, options), "AUTO never falls back to the experimental mode")
        assertEquals(MeasurementMode.STANDALONE_ARUCO, CaptureModes.resolve(ModeChoice.STANDALONE_ARUCO, options))
    }

    @Test
    fun arWithoutDepthKeepsCardMode() {
        val c = DeviceCapabilities(arSupported = true, arDepth = false, calibration = CalibrationStatus.NO_INTRINSICS, segmentation = true)
        assertEquals(listOf(ModeUnavailable.NO_DEPTH), opt(c, MeasurementMode.ARCORE).reasons)
        assertTrue(opt(c, MeasurementMode.CARD).available)
        assertEquals(listOf(ModeUnavailable.NO_FACTORY_INTRINSICS), opt(c, MeasurementMode.STANDALONE_ARUCO).reasons)
        val options = CaptureModes.options(c)
        assertEquals(MeasurementMode.CARD, CaptureModes.resolve(ModeChoice.AUTO, options))
        assertNull(CaptureModes.resolve(ModeChoice.STANDALONE_ARUCO, options), "chosen mode unavailable: nothing else is used")
    }

    @Test
    fun everyCalibrationProblemHasItsReason() {
        val map = mapOf(
            CalibrationStatus.NOT_CHECKED to ModeUnavailable.CALIBRATION_NOT_CHECKED,
            CalibrationStatus.NO_INTRINSICS to ModeUnavailable.NO_FACTORY_INTRINSICS,
            CalibrationStatus.NO_DISTORTION to ModeUnavailable.NO_FACTORY_DISTORTION,
            CalibrationStatus.DISTORTION_CORRECTION_FORCED to ModeUnavailable.DISTORTION_CORRECTION_FORCED,
            CalibrationStatus.SKEWED to ModeUnavailable.CALIBRATION_SKEWED,
            CalibrationStatus.CONVERSION_IMPRECISE to ModeUnavailable.DISTORTION_CONVERSION_IMPRECISE,
            CalibrationStatus.NO_CAMERA to ModeUnavailable.NO_CAMERA,
        )
        for ((status, reason) in map) {
            val c = DeviceCapabilities(true, true, status, true)
            assertEquals(listOf(reason), opt(c, MeasurementMode.STANDALONE_ARUCO).reasons, "$status")
        }
    }

    @Test
    fun missingSegmentationBlocksEveryMode() {
        val c = DeviceCapabilities(true, true, CalibrationStatus.AVAILABLE, segmentation = false)
        CaptureModes.options(c).forEach { assertTrue(ModeUnavailable.SEGMENTATION_MISSING in it.reasons) }
        assertNull(CaptureModes.resolve(ModeChoice.AUTO, CaptureModes.options(c)))
    }

    @Test
    fun streamIntrinsicsFollowCropAndScale() {
        // 4:3 reference array, 16:9 stream: the height is cropped, then everything is scaled.
        val k = CameraCalibration.toStream(3000.0, 3000.0, 2016.0, 1512.0, 4032, 3024, 1920, 1080)
        val s = 1920.0 / 4032
        val offY = (3024 - 4032 * 9.0 / 16) / 2
        assertArrayEquals(doubleArrayOf(3000 * s, 3000 * s, 2016 * s, (1512 - offY) * s), k, 1e-9)
        // Same aspect ratio: plain scaling.
        assertArrayEquals(doubleArrayOf(1500.0, 1500.0, 1000.0, 750.0), CameraCalibration.toStream(3000.0, 3000.0, 2000.0, 1500.0, 4000, 3000, 2000, 1500), 1e-9)
        // Narrower stream (portrait-like crop of the width).
        val n = CameraCalibration.toStream(1000.0, 1000.0, 600.0, 400.0, 1200, 800, 600, 600)
        assertArrayEquals(doubleArrayOf(750.0, 750.0, 300.0, 300.0), n, 1e-9)
    }

    @Test
    fun calibrationFromThePhoneIsNeverGuessed() {
        val cfg = MeasurementConfig.DEFAULT.standalone
        val d = doubleArrayOf(0.1, -0.2, 0.05, 0.001, 0.0)
        fun read(i: DoubleArray?, dist: DoubleArray?, forced: Boolean = false) =
            CameraCalibration.fromPhone(i, dist, forced, 4000, 3000, 1280, 960, cfg).status
        assertEquals(CalibrationStatus.NO_INTRINSICS, read(null, d))
        assertEquals(CalibrationStatus.NO_INTRINSICS, read(doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0), d))
        assertEquals(CalibrationStatus.NO_DISTORTION, read(doubleArrayOf(3000.0, 3000.0, 2000.0, 1500.0, 0.0), null))
        assertEquals(CalibrationStatus.DISTORTION_CORRECTION_FORCED, read(doubleArrayOf(3000.0, 3000.0, 2000.0, 1500.0, 0.0), d, forced = true))
        assertEquals(CalibrationStatus.SKEWED, read(doubleArrayOf(3000.0, 3000.0, 2000.0, 1500.0, 3.0), d))
        val ok = CameraCalibration.fromPhone(doubleArrayOf(3000.0, 3000.0, 2000.0, 1500.0, 0.0), d, false, 4000, 3000, 1280, 960, cfg)
        assertEquals(CalibrationStatus.AVAILABLE, ok.status)
        assertEquals(960.0, ok.calibration!!.fx, 1e-9)
        assertArrayEquals(d, ok.calibration!!.distortion, 0.0)
    }
}
