package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.Point3
import mr.supnum.muacscan.core.model.Pose
import mr.supnum.muacscan.core.model.Quaternion
import mr.supnum.muacscan.core.util.Angles
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.sin

class ViewAngleEstimatorTest {
    // Arm along world Y (vertical, ARCore up axis), mid-point at (0, 0, -600).
    private val shoulder = Point3(0.0, 120.0, -600.0)
    private val elbow = Point3(0.0, -120.0, -600.0)
    private val mid = Point3(0.0, 0.0, -600.0)

    /** Camera on a circle of radius 600 mm around the arm, at angle β from +Z, looking at the arm. */
    private fun cameraAt(betaDeg: Double, tiltDeg: Double = 0.0): Pose {
        val b = Angles.toRad(betaDeg)
        val pos = mid + Point3(600 * sin(b), 0.0, 600 * cos(b))
        // Default camera looks along −Z; rotating by β about +Y makes it look at the arm.
        val yaw = Quaternion.fromAxisAngle(Point3(0.0, 1.0, 0.0), b)
        val pitch = Quaternion.fromAxisAngle(Point3(1.0, 0.0, 0.0), Angles.toRad(tiltDeg))
        return Pose(pos, compose(yaw, pitch))
    }

    private fun compose(q1: Quaternion, q2: Quaternion) = Quaternion(
        q1.w * q2.x + q1.x * q2.w + q1.y * q2.z - q1.z * q2.y,
        q1.w * q2.y - q1.x * q2.z + q1.y * q2.w + q1.z * q2.x,
        q1.w * q2.z + q1.x * q2.y - q1.y * q2.x + q1.z * q2.w,
        q1.w * q2.w - q1.x * q2.x - q1.y * q2.y - q1.z * q2.z,
    )

    @ParameterizedTest
    @ValueSource(doubles = [0.0, 30.0, 60.0, 90.0])
    fun `theta relative to first camera`(beta: Double) {
        val est = ViewAngleEstimator.withFirstCamera(shoulder, elbow, cameraAt(0.0))
        // Rotation about +Y from +Z towards +X; the axis S→E points to −Y (right-handed basis
        // e1 = +Z, e2 = axis × e1 = −X), so θ = −β.
        assertEquals(-beta, Angles.toDeg(est.thetaRad(cameraAt(beta))), 1e-6)
    }

    @Test
    fun `coverage of a 0 to 90 sweep`() {
        val est = ViewAngleEstimator.withFirstCamera(shoulder, elbow, cameraAt(0.0))
        val thetas = listOf(0.0, 30.0, 60.0, 90.0).map { est.thetaRad(cameraAt(it)) }
        assertEquals(90.0, Angles.toDeg(Angles.coverage(thetas)), 1e-6)
    }

    @Test
    fun `camera height along the axis does not change theta`() {
        val est = ViewAngleEstimator.withFirstCamera(shoulder, elbow, cameraAt(0.0))
        val p = cameraAt(45.0)
        val raised = Pose(p.translation + Point3(0.0, 200.0, 0.0), p.rotation)
        assertEquals(-45.0, Angles.toDeg(est.thetaRad(raised)), 1e-6)
    }

    @Test
    fun `obliquity is zero facing the arm and equals the tilt otherwise`() {
        val est = ViewAngleEstimator(shoulder, elbow)
        assertEquals(0.0, est.obliquityDeg(cameraAt(20.0)), 1e-6)
        assertEquals(25.0, est.obliquityDeg(cameraAt(20.0, tiltDeg = 25.0)), 1e-6)
    }

    @Test
    fun `unproject the principal point`() {
        val intr = Intrinsics(1000.0, 1000.0, 320.0, 240.0, 640, 480)
        val p = ViewAngleEstimator.unproject(Point2(320.0, 240.0), 600.0, intr, Pose(Point3.ZERO, Quaternion.IDENTITY))
        assertEquals(Point3(0.0, 0.0, -600.0), p)
        val q = ViewAngleEstimator.unproject(Point2(420.0, 140.0), 500.0, intr, Pose(Point3.ZERO, Quaternion.IDENTITY))
        assertEquals(50.0, q.x, 1e-9); assertEquals(50.0, q.y, 1e-9)
    }

    @Test
    fun `axis parallel to x uses another perpendicular`() {
        val est = ViewAngleEstimator(Point3(0.0, 0.0, 0.0), Point3(100.0, 0.0, 0.0))
        assertEquals(1.0, est.axis.x, 1e-12)
    }
}
