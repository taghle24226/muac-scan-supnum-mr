package mr.supnum.muacscan.ar

import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Test

class ArSessionControllerTest {
    @Test
    fun prefersSmallestEligibleFourThreeSize() {
        val sizes = listOf(1280 to 720, 1600 to 1200, 1280 to 960)
        assertEquals(2, ArSessionController.chooseCameraConfigIndex(sizes, 1000))
    }

    @Test
    fun fallsBackToSmallestEligibleThenWidestAvailable() {
        val sizes = listOf(1920 to 1080, 640 to 480, 1280 to 720)
        assertEquals(2, ArSessionController.chooseCameraConfigIndex(sizes, 1000))
        assertEquals(0, ArSessionController.chooseCameraConfigIndex(sizes, 2000))
        assertEquals(-1, ArSessionController.chooseCameraConfigIndex(emptyList(), 1000))
    }

    @Test
    fun exitBeforeSessionCreationSkipsLateFrames() {
        val controller = ArSessionController(640)
        controller.pause()
        controller.close()
        controller.pause()
        controller.close()
        assertNull(controller.withSession<Unit> { error("late frame accessed a session") })
    }
}
