package mr.supnum.muacscan.core.io

import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.Point3
import mr.supnum.muacscan.core.model.Pose
import mr.supnum.muacscan.core.model.Quaternion
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import javax.imageio.ImageIO

class IoTest {
    @Test
    fun `16-bit png round trip through javax imageio`() {
        val w = 7; val h = 5
        val values = IntArray(w * h) { it * 1873 % 65536 }
        val img = ImageIO.read(ByteArrayInputStream(Png.gray16(w, h, values)))
        assertEquals(w, img.width); assertEquals(h, img.height)
        assertEquals(16, img.colorModel.componentSize[0])
        val back = IntArray(w * h) { img.raster.getSample(it % w, it / w, 0) }
        assertArrayEquals(values, back)
    }

    @Test
    fun `json writer`() {
        val s = Json.write(linkedMapOf("a" to 1, "b" to listOf(1.5, null, true), "c" to "x\"y\n", "d" to 1e-12, "e" to Double.NaN, "f" to emptyMap<String, Any>()))
        assertEquals("{\n \"a\": 1,\n \"b\": [1.5, null, true],\n \"c\": \"x\\\"y\\n\",\n \"d\": 1e-12,\n \"e\": null,\n \"f\": {}\n}", s)
        assertEquals("[600, 0.123456789]", Json.write(listOf(600.0, 0.123456789)))
    }

    private fun sampleFrames() = List(2) { i ->
        SessionArchive.Frame(
            index = i, timestampMs = 1000L + i, jpeg = byteArrayOf(1, 2, 3),
            imageWidth = 1280, imageHeight = 960, intrinsics = Intrinsics(1000.0, 1001.0, 640.0, 480.0, 1280, 960),
            pose = Pose(Point3(1.0, 2.0, 3.0 + i), Quaternion(0.0, 0.0, 0.0, 1.0)), thetaRad = 0.1 * i,
            shoulder = Landmark(Point2(600.0, 300.0), 0.9), elbow = Landmark(Point2(610.0, 700.0), 0.8), wrist = null,
            depthWidth = 4, depthHeight = 3, depthMm = IntArray(12) { 600 + it }, confidence = IntArray(12) { 255 },
            extra = mapOf("z_live_mm" to 601.5),
        )
    }

    private val meta = linkedMapOf<String, Any?>("session_id" to "test-session", "app_version" to "0.0.0", "mode" to "ARCORE", "tape_muac_mm" to 124.0)

    @Test
    fun `session archive layout is deterministic`() {
        val a = ByteArrayOutputStream().also { SessionArchive.write(it, meta, sampleFrames()) }.toByteArray()
        val b = ByteArrayOutputStream().also { SessionArchive.write(it, meta, sampleFrames()) }.toByteArray()
        assertArrayEquals(a, b)
        val names = ArrayList<String>()
        ZipInputStream(ByteArrayInputStream(a)).use { z -> while (true) { val e = z.nextEntry ?: break; names += e.name } }
        assertEquals(
            listOf("session.json", "frames/00.jpg", "frames/00_depth.png", "frames/00_confidence.png", "frames/00.json",
                "frames/01.jpg", "frames/01_depth.png", "frames/01_confidence.png", "frames/01.json"),
            names,
        )
        // Cross-language fixture read by research/tests/test_read_session_zip.py.
        val fixture = File(System.getProperty("user.dir"), "../../research/tests/fixtures/session_v1.zip")
        if (System.getProperty("muac.writeFixtures") == "true") { fixture.parentFile.mkdirs(); fixture.writeBytes(a) }
        assertTrue(fixture.exists(), "fixture missing: run with -Dmuac.writeFixtures=true")
        assertArrayEquals(fixture.readBytes(), a, "SessionArchive format changed: regenerate the fixture and update read_session_zip.py")
    }
}
