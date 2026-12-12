package mr.supnum.muacscan.ar

import org.junit.Assert.assertNull
import org.junit.Test

class ArSessionControllerTest {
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
