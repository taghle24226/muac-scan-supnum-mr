package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Point2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ArmTargetGuideTest {
    private val cfg = MeasurementConfig()

    @Test
    fun `zone length is a child upper arm at 60 cm`() {
        val intr = Intrinsics(1000.0, 1000.0, 640.0, 480.0, 1280, 960)
        // 1000 px × 150 mm / 600 mm.
        assertEquals(250.0, ArmTargetGuide.armLengthInImagePx(intr, cfg), 1e-9)
    }

    @Test
    fun `zone follows the image axis that maps to the screen vertical`() {
        // Portrait phone: image x maps to screen y (sensor rotated 90°), scale 1.5.
        val z = ArmTargetGuide.zone(Point2(540.0, 1100.0), Point2(540.0, 1475.0), Point2(165.0, 1100.0), cfg)
        assertEquals(375.0, z.lengthPx, 1e-9)
        assertEquals(375.0 * cfg.landmarks.initialWidthFractionOfArmLength, z.widthPx, 1e-9)
        assertEquals(Point2(540.0, 912.5), z.shoulder)
        assertEquals(Point2(540.0, 1287.5), z.elbow)
    }

    @Test
    fun `placement says ok, off centre, tilted or none`() {
        val z = TargetZone(Point2(500.0, 1000.0), 400.0, 160.0)
        assertEquals(ArmPlacement.NONE, ArmTargetGuide.placement(z, null, Point2(500.0, 1200.0), cfg))
        assertEquals(ArmPlacement.OK, ArmTargetGuide.placement(z, Point2(520.0, 800.0), Point2(540.0, 1200.0), cfg))
        assertEquals(ArmPlacement.OFF_CENTER, ArmTargetGuide.placement(z, Point2(200.0, 800.0), Point2(200.0, 1200.0), cfg))
        assertEquals(ArmPlacement.OFF_CENTER, ArmTargetGuide.placement(z, Point2(500.0, 300.0), Point2(500.0, 700.0), cfg))
        // Arm at 45°: not hanging along the body.
        assertEquals(ArmPlacement.TILTED, ArmTargetGuide.placement(z, Point2(400.0, 900.0), Point2(600.0, 1100.0), cfg))
        // Upside down (elbow above shoulder) is still vertical.
        assertEquals(ArmPlacement.OK, ArmTargetGuide.placement(z, Point2(500.0, 1200.0), Point2(500.0, 800.0), cfg))
        assertEquals(ArmPlacement.NONE, ArmTargetGuide.placement(z, Point2(1.0, 1.0), Point2(1.0, 1.0), cfg))
    }
}
